package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.ZipFile;
import net.bytebuddy.jar.asm.*;
import org.jspecify.annotations.Nullable;

/** Compare the definitions visible on each path. The first occurrence of a class wins. */
final class Bytecode {
  private Bytecode() {}

  /**
   * What differs.
   *
   * @param changed methods that have to run. The code that the compiler writes for a record is only
   *     in the structure
   */
  record Delta(List<MethodRef> changed, List<String> structure) {}

  static Delta compare(List<Path> oldPath, List<Path> newPath) throws IOException {
    var old = classes(oldPath);
    var next = classes(newPath);
    var names = new TreeSet<>(old.keySet());
    names.addAll(next.keySet());
    List<MethodRef> changed = new ArrayList<>();
    List<String> structure = new ArrayList<>();
    for (String name : names) {
      Path a = old.get(name), b = next.get(name);
      if (Objects.equals(a, b)) continue;
      if (b == null) {
        structure.add("Removed class " + name);
        continue;
      }
      byte[] before = a == null ? new byte[0] : read(a, name);
      byte[] after = read(b, name);
      if (Arrays.equals(before, after)) continue;
      var left = new Definition(before);
      var right = new Definition(after);
      if (a == null) structure.add("Added class " + name);
      else {
        if (!left.parents.equals(right.parents))
          structure.add(
              "Hierarchy of " + name + " changed from " + left.parents + " to " + right.parents);
        for (String field : left.fields)
          if (!right.fields.contains(field)) structure.add("Removed field " + name + "." + field);
        for (String field : right.fields)
          if (!left.fields.contains(field)) structure.add("Added field " + name + "." + field);
        for (var method : left.methods.keySet())
          if (!right.methods.containsKey(method)) structure.add("Removed signature " + method);
      }
      right.methods.forEach(
          (method, writer) -> {
            ClassWriter previous = left.methods.get(method);
            if (previous == null) structure.add("Added signature " + method);
            if (previous != null && Arrays.equals(previous.toByteArray(), writer.toByteArray()))
              return;
            // Whoever removes an equals of their own changes the behaviour, too.
            boolean replaced =
                a != null
                    && (!left.isRecord || (previous != null && !left.generated.contains(method)));
            if (right.generated.contains(method) && !replaced)
              structure.add("Changed code that the compiler wrote for a record " + method);
            else changed.add(method);
          });
    }
    changed.sort(Comparator.comparing(MethodRef::toString));
    return new Delta(List.copyOf(changed), List.copyOf(structure));
  }

  private static Map<String, Path> classes(List<Path> classPath) throws IOException {
    Map<String, Path> found = new HashMap<>();
    for (Path entry : classPath) {
      Path path = entry.toRealPath();
      if (Files.isDirectory(path)) {
        try (var files = Files.walk(path, FileVisitOption.FOLLOW_LINKS)) {
          files
              .filter(Files::isRegularFile)
              .forEach(
                  f ->
                      add(
                          found,
                          path,
                          path.relativize(f).toString().replace(File.separatorChar, '/')));
        }
      } else {
        try (var jar = jar(path)) {
          jar.versionedStream().forEach(file -> add(found, path, file.getName()));
        }
      }
    }
    return found;
  }

  private static void add(Map<String, Path> found, Path path, String file) {
    if (file.endsWith(".class")
        && !file.equals("module-info.class")
        && !file.startsWith("META-INF/")) found.putIfAbsent(file, path);
  }

  private static JarFile jar(Path path) throws IOException {
    return new JarFile(path.toFile(), true, ZipFile.OPEN_READ, JarFile.runtimeVersion());
  }

  private static byte[] read(Path path, String file) throws IOException {
    if (Files.isDirectory(path)) return Files.readAllBytes(path.resolve(file));
    try (var jar = jar(path);
        var input = jar.getInputStream(jar.getJarEntry(file))) {
      return input.readAllBytes();
    }
  }

  private static final class Definition extends ClassVisitor {
    private final Map<MethodRef, ClassWriter> methods = new LinkedHashMap<>();
    private final Set<String> fields = new TreeSet<>();
    private final List<String> parents = new ArrayList<>();
    private final Map<MethodRef, List<String>> bodies = new HashMap<>();
    private final Map<String, String> components = new LinkedHashMap<>();
    private final Set<MethodRef> generated = new HashSet<>();
    private boolean isRecord;
    private String owner = "";

    Definition(byte[] bytes) {
      super(Opcodes.ASM9);
      if (bytes.length != 0)
        new ClassReader(bytes).accept(this, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    @Override
    public void visit(
        int version,
        int access,
        String name,
        @Nullable String signature,
        @Nullable String parent,
        String[] interfaces) {
      owner = name.replace('/', '.');
      isRecord = "java/lang/Record".equals(parent);
      if (parent != null) parents.add(parent);
      parents.addAll(Arrays.asList(interfaces));
    }

    @Override
    public @Nullable RecordComponentVisitor visitRecordComponent(
        String name, String descriptor, @Nullable String signature) {
      components.put(name, descriptor);
      return null;
    }

    @Override
    public void visitEnd() {
      if (!isRecord) return;
      String self = owner.replace('.', '/');
      bodies.forEach(
          (method, body) -> {
            if (body.equals(GeneratedCode.expected(self, components, method)))
              generated.add(method);
          });
    }

    @Override
    public @Nullable FieldVisitor visitField(
        int access,
        String name,
        String descriptor,
        @Nullable String signature,
        @Nullable Object value) {
      fields.add(
          name + " " + descriptor + " flags=" + access + (value == null ? "" : " value=" + value));
      return null;
    }

    @Override
    public MethodVisitor visitMethod(
        int access,
        String name,
        String descriptor,
        @Nullable String signature,
        String @Nullable [] exceptions) {
      // A fresh pool per method resolves constant references without depending on the order
      // of the other methods, fields or constants in either compilation.
      var writer = new ClassWriter(0);
      writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "Method", null, "java/lang/Object", null);
      var method = new MethodRef(owner, name, descriptor);
      methods.put(method, writer);
      var body =
          new GeneratedCode(
              access, writer.visitMethod(access, name, descriptor, signature, exceptions));
      bodies.put(method, body.seen);
      return body;
    }
  }
}
