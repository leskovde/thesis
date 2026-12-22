package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.URLClassLoader;
import java.util.*;
import net.bytebuddy.jar.asm.*;
import org.jspecify.annotations.Nullable;

/** Choose argument slots once, then vary values without dismantling a working object graph. */
final class Variations {
  private interface Edit {
    void apply(List<Value> roots, List<HeapNode> nodes, Random random);
  }

  private final List<Edit> values = new ArrayList<>();
  private final List<Edit> strings = new ArrayList<>();
  private final Snapshot input;

  Variations(Snapshot input, URLClassLoader path) throws IOException {
    this.input = input;
    Queue<Value> pending = new ArrayDeque<>();
    for (int i = 1; i < input.roots().size(); i++) {
      int index = i;
      var v = input.roots().get(i);
      if (v instanceof Value.Primitive p)
        values.add((roots, nodes, r) -> roots.set(index, number(p, r)));
      else pending.add(v);
    }
    boolean[] seen = new boolean[input.nodes().size()];
    while (!pending.isEmpty()) {
      var v = pending.remove();
      if (!(v instanceof Value.Ref ref) || seen[ref.node()]) continue;
      int id = ref.node();
      seen[id] = true;
      HeapNode node = input.nodes().get(id);
      pending.addAll(Snapshot.references(node));
      if (node instanceof HeapNode.Text text)
        strings.add((roots, nodes, r) -> nodes.set(id, new HeapNode.Text(change(text.value(), r))));
      if (node instanceof HeapNode.EnumConstant e) {
        var options = constants(e, path);
        if (!options.isEmpty())
          values.add((roots, nodes, r) -> nodes.set(id, options.get(r.nextInt(options.size()))));
      }
      if (node instanceof HeapNode.Instance obj) fields(id, obj);
      if (node instanceof HeapNode.Array array)
        for (int i = 0; i < array.elements().size(); i++) {
          int slot = i;
          if (array.elements().get(i) instanceof Value.Primitive p)
            values.add(
                (roots, nodes, r) -> {
                  var a = (HeapNode.Array) nodes.get(id);
                  var items = new ArrayList<>(a.elements());
                  items.set(slot, number(p, r));
                  nodes.set(id, new HeapNode.Array(a.type(), items));
                });
        }
    }
  }

  private void fields(int id, HeapNode.Instance obj) {
    for (int i = 0; i < obj.fields().size(); i++) {
      int slot = i;
      var field = obj.fields().get(i);
      if (!(field.value() instanceof Value.Primitive p)) continue;
      // Preserve JVM collection sizes, representation flags and unrelated JDK internals.
      boolean instant = obj.type().equals("java.time.Instant") && field.name().equals("seconds");
      boolean date = obj.type().equals("java.time.LocalDate") && field.name().equals("day");
      if (obj.type().startsWith("java.")
          && !instant
          && !date
          && !(obj.type().startsWith("java.lang.") && field.name().equals("value"))) continue;
      values.add(
          (roots, nodes, r) -> {
            var current = (HeapNode.Instance) nodes.get(id);
            var fields = new ArrayList<>(current.fields());
            var next =
                instant
                    ? new Value.Primitive(p.type(), p.bits() + 3600L * (r.nextInt(337) - 168))
                    : date ? new Value.Primitive(p.type(), 1 + r.nextInt(28)) : number(p, r);
            if ((p.type() == PrimitiveType.INT || p.type() == PrimitiveType.LONG)
                && field.name().toLowerCase(Locale.ROOT).endsWith("percent"))
              next = new Value.Primitive(p.type(), Math.floorMod(next.bits(), 101));
            fields.set(slot, new HeapNode.Field(field.declaringClass(), field.name(), next));
            nodes.set(id, new HeapNode.Instance(obj.type(), fields));
          });
    }
  }

  Snapshot sample(Random r) {
    if (values.isEmpty() && strings.isEmpty()) return input;
    var nodes = new ArrayList<>(input.nodes());
    var roots = new ArrayList<>(input.roots());
    int edits = 1 + r.nextInt(3);
    for (int i = 0; i < edits; i++) {
      var options =
          values.isEmpty() || (!strings.isEmpty() && r.nextInt(5) == 0) ? strings : values;
      options.get(r.nextInt(options.size())).apply(roots, nodes, r);
    }
    return new Snapshot(nodes, roots, input.statics());
  }

  private static String change(String s, Random r) {
    // Preserve the shape of IDs and structured text, including decimal points and whitespace.
    int n = 0, digit = -1;
    for (int i = 0; i < s.length(); i++)
      if (s.charAt(i) >= '0' && s.charAt(i) <= '9' && r.nextInt(++n) == 0) digit = i;
    if (digit < 0) return s + (char) ('a' + r.nextInt(26));
    return s.substring(0, digit)
        + (char) ('0' + (s.charAt(digit) - '0' + 1 + r.nextInt(9)) % 10)
        + s.substring(digit + 1);
  }

  private static Value.Primitive number(Value.Primitive p, Random r) {
    long n = p.bits();
    int delta = r.nextBoolean() ? 1 : -1;
    long v =
        switch (r.nextInt(6)) {
          case 0 -> n + delta;
          case 1 -> n + delta * (1L + r.nextInt(10));
          case 2 -> r.nextInt(3);
          case 3 -> r.nextInt(4096);
          case 4 -> (1 + r.nextInt(10)) * 10L + r.nextInt(3) - 1;
          default -> r.nextInt(128);
        };
    if (n >= 0 && v < 0) v = 0;
    long bits =
        switch (p.type()) {
          case BOOLEAN -> 1 - n;
          case BYTE -> (byte) v;
          case SHORT -> (short) v;
          case CHAR -> (char) v;
          case INT -> (int) v;
          case LONG -> v;
          case FLOAT -> Float.floatToRawIntBits(Float.intBitsToFloat((int) n) + delta);
          case DOUBLE -> Double.doubleToRawLongBits(Double.longBitsToDouble(n) + delta);
        };
    return new Value.Primitive(p.type(), bits);
  }

  private static List<HeapNode.EnumConstant> constants(HeapNode.EnumConstant e, URLClassLoader path)
      throws IOException {
    var options = new ArrayList<HeapNode.EnumConstant>();
    try (var stream = path.getResourceAsStream(e.type().replace('.', '/') + ".class")) {
      if (stream != null)
        new ClassReader(stream)
            .accept(
                new ClassVisitor(Opcodes.ASM9) {
                  @Override
                  public @Nullable FieldVisitor visitField(
                      int access,
                      String name,
                      String desc,
                      @Nullable String signature,
                      @Nullable Object value) {
                    if ((access & Opcodes.ACC_ENUM) != 0 && !name.equals(e.constant()))
                      options.add(new HeapNode.EnumConstant(e.type(), name));
                    return null;
                  }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }
    return options;
  }
}
