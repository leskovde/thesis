package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.replay.JavaCondition;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import org.jspecify.annotations.Nullable;

/** Compiles an author's source against the program. Runs nothing of either. */
public final class ConditionCompiler {
  private ConditionCompiler() {}

  /**
   * The source must hold exactly one {@code static boolean} method that is not private and takes
   * the arguments of the investigated method, optionally after its receiver.
   */
  public static JavaCondition compile(String source, List<Path> classPath, MethodRef investigated)
      throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    if (compiler == null) throw new IOException("Compiling a condition needs a JDK, not a JRE");
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    String path =
        classPath.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
    // Annotation processors found on the class path would run here. No debug information, so that
    // the hash does not depend on it.
    List<String> options =
        List.of("-proc:none", "-implicit:none", "-g:none", "--release", "17", "-classpath", path);
    try (Memory files =
        new Memory(compiler.getStandardFileManager(diagnostics, Locale.ROOT, null))) {
      boolean compiled =
          compiler
              .getTask(null, files, diagnostics, options, null, List.of(new Source(source)))
              .call();
      if (!compiled)
        throw new IllegalArgumentException(
            "The condition does not compile: " + errors(diagnostics.getDiagnostics()));
      Map<String, byte[]> classes = new TreeMap<>();
      files.classes.forEach((name, bytes) -> classes.put(name, bytes.toByteArray()));
      return new JavaCondition(source, predicate(classes, investigated), classes);
    }
  }

  private static String errors(List<Diagnostic<? extends JavaFileObject>> diagnostics) {
    return diagnostics.stream()
        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
        .map(d -> "line " + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT))
        .collect(Collectors.joining("; "));
  }

  private static MethodRef predicate(Map<String, byte[]> classes, MethodRef investigated) {
    String arguments =
        investigated.descriptor().substring(1, investigated.descriptor().indexOf(')'));
    String receiver = "L" + investigated.className().replace('.', '/') + ";";
    List<String> wanted = List.of("(" + arguments + ")Z", "(" + receiver + arguments + ")Z");
    List<MethodRef> found = new ArrayList<>();
    classes.forEach(
        (type, bytes) ->
            new ClassReader(bytes)
                .accept(
                    new ClassVisitor(Opcodes.ASM9) {
                      @Override
                      public @Nullable MethodVisitor visitMethod(
                          int access,
                          String name,
                          String descriptor,
                          @Nullable String signature,
                          String @Nullable [] exceptions) {
                        if ((access & Opcodes.ACC_STATIC) != 0
                            && (access & Opcodes.ACC_PRIVATE) == 0
                            && wanted.contains(descriptor))
                          found.add(new MethodRef(type, name, descriptor));
                        return null;
                      }
                    },
                    ClassReader.SKIP_CODE));
    if (found.size() != 1)
      throw new IllegalArgumentException(
          "A condition needs exactly one non-private static method with a descriptor of "
              + wanted
              + ", found "
              + found);
    return found.get(0);
  }

  private static final class Source extends SimpleJavaFileObject {
    private final String text;

    Source(String text) {
      super(URI.create("memory:///Condition.java"), Kind.SOURCE);
      this.text = text;
    }

    /** The author may name a public class at will. */
    @Override
    public boolean isNameCompatible(String simpleName, Kind kind) {
      return kind == Kind.SOURCE;
    }

    @Override
    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
      return text;
    }
  }

  /** Keeps the classes off the disk, where something could replace them before they are hashed. */
  private static final class Memory extends ForwardingJavaFileManager<JavaFileManager> {
    private final Map<String, ByteArrayOutputStream> classes = new TreeMap<>();

    Memory(JavaFileManager files) {
      super(files);
    }

    @Override
    public JavaFileObject getJavaFileForOutput(
        Location location, String name, JavaFileObject.Kind kind, FileObject sibling) {
      return new SimpleJavaFileObject(
          URI.create("memory:///" + name.replace('.', '/') + kind.extension), kind) {
        @Override
        public OutputStream openOutputStream() {
          ByteArrayOutputStream bytes = new ByteArrayOutputStream();
          classes.put(name, bytes);
          return bytes;
        }
      };
    }
  }
}
