package cz.cuni.mff.d3s.autodebugger.agent;

import com.sun.tools.attach.VirtualMachine;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Stream;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import org.jspecify.annotations.Nullable;

/** A real, separate JVM running one of the programs under {@code demo.target}. */
final class Target implements AutoCloseable {
  private final Process process;
  private final BufferedReader output;
  private final PrintWriter input;
  private final Path errors;

  private Target(Process process, Path errors) {
    this.process = process;
    this.errors = errors;
    this.output = process.inputReader(StandardCharsets.UTF_8);
    this.input =
        new PrintWriter(
            new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8), true);
  }

  static Target start(
      Path java, List<String> options, Path folder, String extraClassPath, String... program)
      throws IOException {
    List<String> command = new ArrayList<>(List.of(java.toString(), "-Xmx256m"));
    command.addAll(options);
    command.addAll(List.of("-cp", classes() + extraClassPath));
    command.addAll(List.of(program));
    Path errors = folder.resolve("errors.txt");
    return new Target(new ProcessBuilder(command).redirectError(errors.toFile()).start(), errors);
  }

  /** Only the test classes, so that the target cannot see any class of the recorder. */
  static String classes() {
    return Arrays.stream(System.getProperty("java.class.path").split(":", -1))
        .filter(entry -> entry.endsWith("/classes/java/test"))
        .findFirst()
        .orElseThrow();
  }

  static Path java(int version) {
    if (Runtime.version().feature() == version) {
      return Path.of(System.getProperty("java.home"), "bin", "java");
    }
    return Path.of(
        System.getProperty("user.home"), ".jenv", "versions", "" + version, "bin", "java");
  }

  long pid() {
    return process.pid();
  }

  boolean isAlive() {
    return process.isAlive();
  }

  String readLine() throws IOException {
    String line = output.readLine();
    if (line == null) {
      throw new IOException("the target ended: " + errors());
    }
    return line;
  }

  String ask(String command) throws IOException {
    input.println(command);
    return readLine();
  }

  /** Lets every worker finish some laps; returns the latest lap each has begun. */
  int[] laps(int count) throws IOException {
    return Arrays.stream(ask("laps " + count).split(" ", -1))
        .skip(1)
        .mapToInt(Integer::parseInt)
        .toArray();
  }

  String errors() throws IOException {
    return Files.readString(errors);
  }

  void awaitExit() throws InterruptedException {
    if (!process.waitFor(60, TimeUnit.SECONDS)) {
      throw new IllegalStateException("the target does not end");
    }
  }

  void kill() throws InterruptedException {
    process.destroyForcibly();
    awaitExit();
  }

  @Override
  public void close() {
    process.destroyForcibly();
  }

  /** What bytecode the JVM uses for the classes now, according to an unrelated agent. */
  Map<String, String> witness(Path folder, String... classes) throws Exception {
    Path jar = witnessJar(folder);
    Path seen = Files.createTempDirectory(folder, "seen");
    VirtualMachine machine = VirtualMachine.attach("" + pid());
    try {
      machine.loadAgent(jar.toString(), seen + "," + String.join(",", classes));
    } finally {
      machine.detach();
    }
    Map<String, String> result = new TreeMap<>();
    for (String name : classes) {
      result.put(name, normalised(Files.readAllBytes(seen.resolve(name))));
    }
    return result;
  }

  /** The agents under {@code demo.witness}. */
  static Path witnessJar(Path folder) throws IOException {
    Path jar = folder.resolve("witness.jar");
    if (!Files.exists(jar)) {
      Manifest manifest = new Manifest();
      manifest.getMainAttributes().putValue("Premain-Class", "demo.witness.Gap");
      manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
      manifest.getMainAttributes().putValue("Agent-Class", "demo.witness.Witness");
      manifest.getMainAttributes().putValue("Can-Retransform-Classes", "true");
      Path compiled = Path.of(classes(), "demo", "witness");
      try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest);
          Stream<Path> files = Files.list(compiled)) {
        for (Path file : files.toList()) {
          out.putNextEntry(new JarEntry("demo/witness/" + file.getFileName()));
          Files.copy(file, out);
        }
      }
    }
    return jar;
  }

  /** The class as the compiler wrote it, in the same form as the answers of the witness. */
  static String compiled(String name) throws IOException {
    return normalised(Files.readAllBytes(Path.of(classes(), name.replace('.', '/') + ".class")));
  }

  /**
   * Every method by itself, in alphabetical order, each with a constant pool of its own. HotSpot
   * reorders methods and renumbers duplicate constants whenever it reconstructs a class file, so
   * the raw bytes differ even without any agent.
   */
  private static String normalised(byte[] bytes) {
    Map<String, Integer> methods = new TreeMap<>();
    ClassVisitor split =
        new ClassVisitor(Opcodes.ASM9) {
          @Override
          public MethodVisitor visitMethod(
              int access,
              String name,
              String descriptor,
              @Nullable String signature,
              String @Nullable [] exceptions) {
            ClassWriter alone = new ClassWriter(0);
            alone.visit(Opcodes.V17, 0, "Alone", null, "java/lang/Object", null);
            return new MethodVisitor(
                Opcodes.ASM9, alone.visitMethod(access, name, descriptor, signature, exceptions)) {
              @Override
              public void visitEnd() {
                super.visitEnd();
                methods.put(name + descriptor, Arrays.hashCode(alone.toByteArray()));
              }
            };
          }
        };
    new ClassReader(bytes).accept(split, ClassReader.SKIP_DEBUG);
    boolean isInstrumented =
        new String(bytes, StandardCharsets.ISO_8859_1).contains("agent/boot/Bridge");
    return (isInstrumented ? "instrumented " : "plain ") + methods;
  }
}
