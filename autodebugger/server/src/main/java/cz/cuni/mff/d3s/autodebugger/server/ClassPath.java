package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import org.jspecify.annotations.Nullable;

/**
 * Lists the methods with a body in directories and JARs, directories first, without loading them.
 */
final class ClassPath {
  private static final int UNRECORDABLE =
      Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE | Opcodes.ACC_SYNTHETIC;

  private ClassPath() {}

  static List<MethodRef> methods(List<Path> entries) throws IOException {
    List<MethodRef> found = new ArrayList<>();
    for (Path entry : entries) if (Files.isDirectory(entry)) directory(entry, found);
    for (Path entry : entries) if (Files.isRegularFile(entry)) jar(entry, found);
    return found.stream().distinct().toList();
  }

  private static void directory(Path root, List<MethodRef> found) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(f -> isClass(f.toString())).sorted().toList())
        read(Files.readAllBytes(file), found);
    }
  }

  private static void jar(Path file, List<MethodRef> found) throws IOException {
    try (JarFile jar = new JarFile(file.toFile())) {
      for (var entry : jar.stream().filter(e -> isClass(e.getName())).toList())
        try (InputStream in = jar.getInputStream(entry)) {
          read(in.readAllBytes(), found);
        }
    }
  }

  private static boolean isClass(String name) {
    return name.endsWith(".class") && !name.endsWith("-info.class") && !name.contains("META-INF");
  }

  private static void read(byte[] bytes, List<MethodRef> found) {
    ClassReader reader;
    try {
      reader = new ClassReader(bytes);
    } catch (IllegalArgumentException newerThanThisReader) {
      return; // The class can still be recorded by typing its name.
    }
    String owner = reader.getClassName().replace('/', '.');
    reader.accept(
        new ClassVisitor(Opcodes.ASM9) {
          @Override
          public @Nullable MethodVisitor visitMethod(
              int access,
              String name,
              String descriptor,
              @Nullable String signature,
              String @Nullable [] exceptions) {
            if ((access & UNRECORDABLE) == 0 && !name.equals("<clinit>"))
              found.add(new MethodRef(owner, name, descriptor));
            return null;
          }
        },
        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
  }
}
