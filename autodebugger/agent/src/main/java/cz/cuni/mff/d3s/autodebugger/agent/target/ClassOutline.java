package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.capture.StaticRead;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;
import org.jspecify.annotations.Nullable;

/** Facts about a class file that must be known before it is rewritten. */
final class ClassOutline extends ClassVisitor {
  /** One method; filled in while its code is visited. */
  static final class Method {
    final int access;
    final String name;
    final String descriptor;
    int maxLocals;

    /** Calls to {@code super(...)} or {@code this(...)}; exactly one in ordinary constructors. */
    int initialisations;

    private final Set<StaticRead> reads = new LinkedHashSet<>();
    private final Set<String> ownCalls = new LinkedHashSet<>();

    Method(int access, String name, String descriptor) {
      this.access = access;
      this.name = name;
      this.descriptor = descriptor;
    }

    boolean is(int flag) {
      return (access & flag) != 0;
    }

    boolean isConstructor() {
      return name.equals("<init>");
    }

    String key() {
      return name + descriptor;
    }
  }

  private final Map<String, Method> methods = new LinkedHashMap<>();
  private String internalName = "";
  private List<String> supertypes = List.of();
  private int version;

  private ClassOutline() {
    super(Opcodes.ASM9);
  }

  static ClassOutline of(ClassReader reader) {
    ClassOutline outline = new ClassOutline();
    reader.accept(outline, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
    return outline;
  }

  Collection<Method> methods() {
    return methods.values();
  }

  @Nullable Method method(String name, String descriptor) {
    return methods.get(name + descriptor);
  }

  int majorVersion() {
    return version & 0xffff;
  }

  /** Binary names of the direct superclass and interfaces. */
  List<String> supertypes() {
    return supertypes;
  }

  /**
   * Static fields read by a method or by methods of the same class that it may call, lambda bodies
   * included. Fields of JDK classes are left out.
   */
  List<StaticRead> staticReads(Method from) {
    Set<StaticRead> reads = new LinkedHashSet<>();
    Set<String> visited = new LinkedHashSet<>(Set.of(from.key()));
    Deque<Method> pending = new ArrayDeque<>(List.of(from));
    while (!pending.isEmpty()) {
      Method method = pending.remove();
      reads.addAll(method.reads);
      for (String call : method.ownCalls) {
        Method callee = methods.get(call);
        if (callee != null && visited.add(call)) {
          pending.add(callee);
        }
      }
    }
    return List.copyOf(reads);
  }

  @Override
  public void visit(
      int version,
      int access,
      String name,
      @Nullable String signature,
      @Nullable String superName,
      String @Nullable [] interfaces) {
    this.version = version;
    this.internalName = name;
    List<String> names = new ArrayList<>();
    if (superName != null) {
      names.add(superName.replace('/', '.'));
    }
    if (interfaces != null) {
      for (String each : interfaces) {
        names.add(each.replace('/', '.'));
      }
    }
    this.supertypes = names;
  }

  @Override
  public MethodVisitor visitMethod(
      int access,
      String name,
      String descriptor,
      @Nullable String signature,
      String @Nullable [] exceptions) {
    Method method = new Method(access, name, descriptor);
    methods.put(method.key(), method);
    return new CodeReader(method, internalName);
  }

  private static final class CodeReader extends MethodVisitor {
    private final Method method;
    private final String self;
    private final ConstructorScan scan = new ConstructorScan();

    CodeReader(Method method, String self) {
      super(Opcodes.ASM9);
      this.method = method;
      this.self = self;
    }

    @Override
    public void visitTypeInsn(int opcode, String type) {
      scan.sawType(opcode);
    }

    @Override
    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
      if (opcode == Opcodes.GETSTATIC && !isJdk(owner) && name.indexOf('$') < 0) {
        char kind = descriptor.charAt(0);
        method.reads.add(new StaticRead(owner.replace('/', '.'), name, kind == '[' ? 'L' : kind));
      }
    }

    @Override
    public void visitMethodInsn(
        int opcode, String owner, String name, String descriptor, boolean isInterface) {
      if (method.isConstructor() && scan.isInitialisation(opcode, name)) {
        method.initialisations++;
      }
      if (owner.equals(self)) {
        method.ownCalls.add(name + descriptor);
      }
    }

    @Override
    public void visitInvokeDynamicInsn(
        String name, String descriptor, Handle bootstrap, Object... arguments) {
      for (Object argument : arguments) {
        if (argument instanceof Handle handle && handle.getOwner().equals(self)) {
          method.ownCalls.add(handle.getName() + handle.getDesc());
        }
      }
    }

    @Override
    public void visitJumpInsn(int opcode, Label label) {}

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {
      method.maxLocals = maxLocals;
    }
  }

  static boolean isJdk(String owner) {
    return owner.startsWith("java/")
        || owner.startsWith("javax/")
        || owner.startsWith("jdk/")
        || owner.startsWith("sun/");
  }

  /**
   * Tells {@code super(...)} and {@code this(...)} from the construction of other objects, by
   * matching each constructor call with the {@code new} before it.
   */
  static final class ConstructorScan {
    private int unfinished;

    void sawType(int opcode) {
      if (opcode == Opcodes.NEW) {
        unfinished++;
      }
    }

    boolean isInitialisation(int opcode, String name) {
      if (opcode != Opcodes.INVOKESPECIAL || !name.equals("<init>")) {
        return false;
      }
      if (unfinished == 0) {
        return true;
      }
      unfinished--;
      return false;
    }
  }

  /** Descriptor characters of a method's parameters, arrays and objects both as {@code L}. */
  static String kinds(String descriptor) {
    StringBuilder kinds = new StringBuilder();
    for (Type type : Type.getArgumentTypes(descriptor)) {
      kinds.append(kind(type));
    }
    return kinds.toString();
  }

  static char returnKind(String descriptor) {
    return kind(Type.getReturnType(descriptor));
  }

  private static char kind(Type type) {
    return type.getSort() >= Type.ARRAY ? 'L' : type.getDescriptor().charAt(0);
  }
}
