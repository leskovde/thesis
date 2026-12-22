package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import net.bytebuddy.jar.asm.*;
import org.jspecify.annotations.Nullable;

/**
 * A deliberately small sufficient test for the ratchet. Follow statically resolved calls through
 * identical classes. Anything we cannot resolve, including callbacks, needs review.
 */
final class StableCode implements AutoCloseable {
  private final URLClassLoader old;
  private final URLClassLoader next;
  private final boolean identical;

  StableCode(List<Path> left, List<Path> right, Binding binding) throws IOException {
    old = loader(left);
    next = loader(right);
    identical = binding.oldPath().equals(binding.newPath());
  }

  private static URLClassLoader loader(List<Path> path) throws IOException {
    List<URL> urls = new ArrayList<>();
    for (Path p : path) urls.add(p.toUri().toURL());
    return new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
  }

  boolean unchanged(MethodRef predicate) throws IOException {
    if (identical) return true;
    Queue<MethodRef> pending = new ArrayDeque<>();
    Set<MethodRef> seen = new HashSet<>();
    pending.add(predicate);
    while (!pending.isEmpty()) {
      var ref = pending.remove();
      if (!seen.add(ref)) continue;
      String owner = ref.className().replace('.', '/');
      if (scalar(owner)) continue;
      if (owner.startsWith("java/")) return false;
      byte[] left = read(old, owner);
      if (left.length == 0 || !Arrays.equals(left, read(next, owner))) return false;
      var reader = new ClassReader(left);
      if (!Set.of("java/lang/Object", "java/lang/Record").contains(reader.getSuperName())
          || reader.getInterfaces().length != 0) return false;
      var scan = new Scan(ref, pending, (reader.getAccess() & Opcodes.ACC_FINAL) != 0);
      reader.accept(scan, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
      if (!scan.found || !scan.safe) return false;
      for (String type : scan.types) {
        if (scalar(type) || type.equals("java/lang/String") || type.matches("\\[[ZBCSIJFD]"))
          continue;
        byte[] source = read(old, type);
        if (source.length == 0
            || !Arrays.equals(source, read(next, type))
            || (new ClassReader(source).getAccess() & Opcodes.ACC_FINAL) == 0) return false;
      }
    }
    return true;
  }

  private static boolean scalar(String owner) {
    return Set.of(
            "java/lang/Integer",
            "java/lang/Long",
            "java/lang/Double",
            "java/lang/Float",
            "java/lang/Short",
            "java/lang/Character",
            "java/lang/Boolean",
            "java/lang/Byte",
            "java/lang/Math",
            "java/lang/StrictMath")
        .contains(owner);
  }

  private static byte[] read(URLClassLoader path, String owner) throws IOException {
    URL file = path.findResource(owner + ".class");
    if (file == null) return new byte[0];
    try (var stream = file.openStream()) {
      return stream.readAllBytes();
    }
  }

  @Override
  public void close() throws IOException {
    try {
      old.close();
    } finally {
      next.close();
    }
  }

  private static final class Scan extends ClassVisitor {
    private final MethodRef ref;
    private final Queue<MethodRef> pending;
    private final boolean fixed;
    private final Set<String> types = new HashSet<>();
    private boolean found;
    private boolean safe = true;

    Scan(MethodRef ref, Queue<MethodRef> pending, boolean fixed) {
      super(Opcodes.ASM9);
      this.ref = ref;
      this.pending = pending;
      this.fixed = fixed;
    }

    @Override
    public @Nullable MethodVisitor visitMethod(
        int access,
        String name,
        String desc,
        @Nullable String signature,
        String @Nullable [] exceptions) {
      if (name.equals("<clinit>")) safe = false;
      if (!name.equals(ref.name()) || !desc.equals(ref.descriptor())) return null;
      found = true;
      if ((access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0
          || (!fixed
              && (access & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_PRIVATE)) == 0))
        safe = false;
      return new MethodVisitor(Opcodes.ASM9) {
        @Override
        public void visitTypeInsn(int opcode, String type) {
          types.add(type);
        }

        @Override
        public void visitTryCatchBlock(
            Label start, Label end, Label handler, @Nullable String type) {
          safe = false;
        }

        @Override
        public void visitMethodInsn(
            int opcode, String owner, String name, String descriptor, boolean itf) {
          if (scalar(owner)) {
            if (descriptor.contains("L") || descriptor.contains("[") || name.equals("random"))
              safe = false;
          } else pending.add(new MethodRef(owner.replace('/', '.'), name, descriptor));
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String desc) {
          if (opcode != Opcodes.GETFIELD || !owner.replace('/', '.').equals(ref.className()))
            safe = false;
        }

        @Override
        public void visitInvokeDynamicInsn(
            String name, String descriptor, Handle bootstrap, Object... args) {
          safe = false;
        }

        @Override
        public void visitLdcInsn(Object value) {
          if (value instanceof Handle || value instanceof ConstantDynamic || value instanceof Type)
            safe = false;
        }
      };
    }
  }
}
