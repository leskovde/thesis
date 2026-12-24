package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.Pattern;
import net.bytebuddy.jar.asm.*;
import net.bytebuddy.jar.asm.commons.*;
import org.jspecify.annotations.Nullable;

/**
 * The program that was recorded and the one that is replayed, which may be another version of it.
 * Compilers number what has no name in the source, such as {@code lambda$total$2} and {@code
 * Shop$1}, so in another version the same name can mean other code. This finds the same code again.
 *
 * <p>Two methods are the same if their bytecode is, without debug information. Numbered methods and
 * classes that they mention must be the same in turn, whatever their numbers. What has a name in
 * the source is compared by that name only: its code may differ, as in any replay on a new version.
 */
final class Programs {
  private static final Pattern NUMBERED_CLASS = Pattern.compile(".*\\$\\d.*");

  /** The class files of one version. Nothing of them is ever run from here. */
  private static final class Version {
    final URLClassLoader files;
    final Map<String, Optional<String>> known = new HashMap<>();
    final Map<String, Optional<Shape>> shapes = new HashMap<>();

    Version(URL[] urls) {
      files = new URLClassLoader(urls, null);
    }
  }

  private final Version replayed;
  private final @Nullable Version recorded;
  private final boolean isSame;

  /**
   * @param recorded the class path of the recorded program, or empty if nobody knows it
   */
  Programs(URL[] replayed, URL[] recorded) {
    this.replayed = new Version(replayed);
    this.recorded = recorded.length == 0 ? null : new Version(recorded);
    isSame = Arrays.equals(replayed, recorded);
  }

  static boolean isNumbered(MethodRef method) {
    return method.name().indexOf('$') >= 0 || isNumbered(method.className());
  }

  private static boolean isNumbered(String type) {
    return NUMBERED_CLASS.matcher(type).matches();
  }

  /** Whether anybody can say what a numbered name of the recording means. */
  boolean knowsRecorded() {
    return recorded != null;
  }

  /** The methods of the replayed program with the code of this one of the recorded program. */
  List<MethodRef> replayed(MethodRef method) {
    return find(method, recorded, replayed);
  }

  /** The other way round. */
  List<MethodRef> recorded(MethodRef method) {
    return find(method, replayed, recorded);
  }

  private List<MethodRef> find(MethodRef method, @Nullable Version from, @Nullable Version to) {
    if (isSame || !isNumbered(method)) return List.of(method);
    if (from == null || to == null) return List.of();
    String owner = method.className().replace('.', '/');
    if (isNumbered(owner)) {
      Optional<String> before = type(owner, from);
      return before.isPresent() && before.equals(type(owner, to)) ? List.of(method) : List.of();
    }
    Optional<String> code = code(owner, method.name(), method.descriptor(), from);
    if (code.isEmpty()) return List.of();
    List<MethodRef> found = new ArrayList<>();
    for (String name : names(owner, method.descriptor(), to))
      if (code.equals(code(owner, name, method.descriptor(), to)))
        found.add(new MethodRef(method.className(), name, method.descriptor()));
    return found;
  }

  /** The instance fields of a class file, in order, and the class above it. */
  private record Shape(Map<String, String> fields, @Nullable String parent) {}

  private final Map<String, Map<String, String>> added = new HashMap<>();

  /**
   * The instance fields, with descriptors, that the replayed version added to a class. None if it
   * also removed, renamed, reordered or retyped one: then nobody can say which is which. A numbered
   * class may be another one now.
   */
  synchronized Map<String, String> added(String type) {
    Map<String, String> known = added.get(type);
    if (known == null) {
      known = findAdded(type.replace('.', '/'));
      added.put(type, known);
    }
    return known;
  }

  private Map<String, String> findAdded(String owner) {
    if (isSame || recorded == null || isNumbered(owner)) return Map.of();
    Shape before = shape(owner, recorded);
    Shape now = shape(owner, replayed);
    if (before == null || now == null) return Map.of();
    Map<String, String> kept = new LinkedHashMap<>(now.fields);
    kept.keySet().retainAll(before.fields.keySet());
    if (!List.copyOf(kept.entrySet()).equals(List.copyOf(before.fields.entrySet())))
      return Map.of();
    Map<String, String> more = new LinkedHashMap<>(now.fields);
    more.keySet().removeAll(before.fields.keySet());
    return more;
  }

  /** The added field that this instruction reads or writes, if it is one. */
  Optional<AddedField> added(String owner, String name, String descriptor) {
    for (String type = owner; type != null; ) {
      Shape shape = shape(type, replayed);
      if (shape == null) break;
      if (descriptor.equals(shape.fields.get(name))) {
        String declaring = type.replace('/', '.');
        return added(declaring).containsKey(name)
            ? Optional.of(new AddedField(declaring, name))
            : Optional.empty();
      }
      type = shape.parent;
    }
    return Optional.empty();
  }

  /** Whether the replayed program may have fields that the recorded one did not have. */
  boolean mayAdd() {
    return !isSame && recorded != null;
  }

  private static @Nullable Shape shape(String owner, Version version) {
    Optional<Shape> known = version.shapes.get(owner);
    if (known == null) {
      byte[] bytes = read(owner, version);
      known = bytes == null ? Optional.empty() : Optional.of(shape(bytes));
      version.shapes.put(owner, known);
    }
    return known.orElse(null);
  }

  private static Shape shape(byte[] bytes) {
    Map<String, String> fields = new LinkedHashMap<>();
    ClassReader reader = new ClassReader(bytes);
    reader.accept(
        new ClassVisitor(Opcodes.ASM9) {
          @Override
          public @Nullable FieldVisitor visitField(
              int access,
              String name,
              String descriptor,
              @Nullable String signature,
              @Nullable Object value) {
            if ((access & Opcodes.ACC_STATIC) == 0) fields.put(name, descriptor);
            return null;
          }
        },
        ClassReader.SKIP_CODE);
    return new Shape(fields, reader.getSuperName());
  }

  private static List<String> names(String owner, String descriptor, Version version) {
    List<String> names = new ArrayList<>();
    byte[] bytes = read(owner, version);
    if (bytes == null) return names;
    new ClassReader(bytes)
        .accept(
            new ClassVisitor(Opcodes.ASM9) {
              @Override
              public @Nullable MethodVisitor visitMethod(
                  int access,
                  String name,
                  String found,
                  @Nullable String signature,
                  String @Nullable [] exceptions) {
                if (name.indexOf('$') >= 0 && found.equals(descriptor)) names.add(name);
                return null;
              }
            },
            ClassReader.SKIP_CODE);
    return names;
  }

  private static Optional<String> type(String owner, Version version) {
    return version.known.computeIfAbsent(owner, key -> new Prints(version).of(owner, null, null));
  }

  private static Optional<String> code(
      String owner, String name, String descriptor, Version version) {
    return version.known.computeIfAbsent(
        owner + "." + name + descriptor, key -> new Prints(version).of(owner, name, descriptor));
  }

  private static byte @Nullable [] read(String owner, Version version) {
    try (InputStream input = version.files.getResourceAsStream(owner + ".class")) {
      return input == null ? null : input.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Digests of code in which each numbered name is replaced by the digest of what it means. Only
   * the first result is kept: those inside may refer back to it, and then do not say everything.
   */
  private static final class Prints extends Remapper {
    private final Version version;
    private final List<String> open = new ArrayList<>();

    Prints(Version version) {
      this.version = version;
    }

    /** The digest of a method, or of the whole class without a name. */
    Optional<String> of(String owner, @Nullable String name, @Nullable String descriptor) {
      byte[] bytes = read(owner, version);
      if (bytes == null) return Optional.empty();
      open.add(owner + "." + name + descriptor);
      ClassWriter copy = new ClassWriter(0);
      ClassVisitor renamed = new ClassRemapper(copy, this);
      boolean[] found = {name == null};
      new ClassReader(bytes)
          .accept(name == null ? renamed : only(renamed, name, descriptor, found), SKIPPED);
      open.remove(open.size() - 1);
      return found[0] ? Optional.of(JavaProperty.digest(copy.toByteArray())) : Optional.empty();
    }

    private static final int SKIPPED = ClassReader.SKIP_DEBUG;

    private static ClassVisitor only(
        ClassVisitor out, String wanted, @Nullable String descriptor, boolean[] found) {
      out.visit(Opcodes.V17, 0, "Code", null, "java/lang/Object", null);
      return new ClassVisitor(Opcodes.ASM9) {
        @Override
        public @Nullable MethodVisitor visitMethod(
            int access,
            String name,
            String desc,
            @Nullable String signature,
            String @Nullable [] exceptions) {
          if (!name.equals(wanted) || !desc.equals(descriptor)) return null;
          found[0] = true;
          return out.visitMethod(access, "code", desc, null, exceptions);
        }
      };
    }

    @Override
    public String map(String type) {
      return isNumbered(type) ? type + "#" + meaning(type, null, null) : type;
    }

    @Override
    public String mapMethodName(String owner, String name, String descriptor) {
      return name.indexOf('$') >= 0 ? "#" + meaning(owner, name, descriptor) : name;
    }

    private String meaning(String owner, @Nullable String name, @Nullable String descriptor) {
      int above = open.indexOf(owner + "." + name + descriptor);
      if (above >= 0) return "above " + above;
      // Without a class file it belongs to the JDK, whose numbers this JVM fixes.
      return of(owner, name, descriptor).orElse(owner + "." + name);
    }
  }
}
