package cz.cuni.mff.d3s.autodebugger.replay;

import static net.bytebuddy.jar.asm.Opcodes.*;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.HashMap;
import java.util.Map;
import net.bytebuddy.jar.asm.*;

/**
 * Weaves a check into every instruction of one method through which application code can get hold
 * of a gap. Once it has a reference, nothing tells a harmless use (passing it on, comparing it)
 * from a harmful one, so getting it already counts as a read. Only arguments of the replayed method
 * are there from the start, and are read when they are first used. So are those of the methods
 * behind recorded lambdas, which get what the lambda captured.
 */
final class GapReads extends Peephole {
  private static final String GAPS = Type.getInternalName(Gaps.class);

  private final StaticReads statics;
  private final Lambdas lambdas;
  private final Programs programs;
  private final String self;
  private final int arguments;
  private final int free;
  private final boolean initializer;
  private final boolean isConstructor;
  private final boolean hasReceiver;
  private final int first;

  /**
   * @param arguments local variables that hold arguments of the replayed method or of one behind a
   *     recorded lambda, 0 if this is another method
   * @param free the first unused local variable
   */
  GapReads(
      MethodVisitor out, Gaps gaps, String self, int access, String name, int arguments, int free) {
    super(out);
    statics = gaps.statics;
    lambdas = gaps.lambdas;
    programs = gaps.programs;
    this.self = self;
    this.arguments = arguments;
    this.free = free;
    initializer = name.equals("<clinit>");
    isConstructor = name.equals("<init>");
    hasReceiver = (access & ACC_STATIC) == 0 && !name.equals("<init>");
    first = hasReceiver || name.equals("<init>") ? 1 : 0;
  }

  static void check(MethodVisitor out, String name) {
    out.visitMethodInsn(INVOKESTATIC, GAPS, name, "(Ljava/lang/Object;)V", false);
  }

  private void call(String name, String descriptor) {
    mv.visitMethodInsn(INVOKESTATIC, GAPS, name, descriptor, false);
  }

  @Override
  public void visitCode() {
    super.visitCode();
    if (initializer) call("enteredInitializer", "()V");
    if (hasReceiver) {
      // JDK code can call hashCode, compareTo or run on a gap that no application code loaded.
      mv.visitVarInsn(ALOAD, 0);
      check(mv, "loaded");
    }
  }

  @Override
  public void visitInsn(int opcode) {
    if (initializer && opcode == RETURN) call("leftInitializer", "()V");
    super.visitInsn(opcode);
    if (opcode == AALOAD) loaded();
  }

  @Override
  public void visitVarInsn(int opcode, int variable) {
    super.visitVarInsn(opcode, variable);
    if (opcode == ALOAD && first <= variable && variable < arguments) loaded();
  }

  @Override
  public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
    if (opcode == GETFIELD || opcode == PUTFIELD) unknown(opcode, owner, name, descriptor);
    super.visitFieldInsn(opcode, owner, name, descriptor);
    boolean isStatic = opcode == GETSTATIC || opcode == PUTSTATIC;
    // While its own initialiser runs, a class has exactly the state that the initialiser made.
    if (isStatic && !(initializer && owner.equals(self)) && !Catalogue.isPlatform(owner)) {
      mv.visitLdcInsn(statics.number(owner, name, descriptor));
      call(opcode == GETSTATIC ? "readStatic" : "wroteStatic", "(I)V");
    }
    if ((opcode == GETFIELD || opcode == GETSTATIC) && isReference(Type.getType(descriptor)))
      loaded();
  }

  /** Checks fields that this version added. Constructors only write those of new objects. */
  private void unknown(int opcode, String owner, String name, String descriptor) {
    var added = programs.added(owner, name, descriptor);
    if (added.isEmpty() || (opcode == PUTFIELD && isConstructor)) return;
    if (opcode == GETFIELD) super.visitInsn(DUP);
    else if (Type.getType(descriptor).getSize() == 1) {
      super.visitInsn(DUP2);
      super.visitInsn(POP);
    } else {
      super.visitInsn(DUP2_X1);
      super.visitInsn(POP2);
      super.visitInsn(DUP_X2);
    }
    mv.visitLdcInsn(added.get().declaringClass());
    mv.visitLdcInsn(added.get().name());
    call(
        opcode == GETFIELD ? "readField" : "wroteField",
        "(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;)V");
  }

  @Override
  public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
    if (owner.equals("java/lang/invoke/MethodHandles$Lookup")) {
      if (name.equals("findStaticVarHandle")
          || name.equals("findVarHandle")
          || name.equals("findGetter")) {
        super.visitMethodInsn(
            INVOKESTATIC, GAPS, name, desc.replace("(", "(L" + owner + ";"), false);
        return;
      }
      if (name.equals("unreflectVarHandle") || name.equals("unreflectGetter")) {
        super.visitInsn(DUP);
        call("reflected", "(Ljava/lang/reflect/Field;)V");
        super.visitInsn(DUP);
        call("unreflected", "(Ljava/lang/reflect/Field;)V");
      }
    }
    if (owner.equals("java/lang/reflect/Field")
        && name.startsWith("get")
        && desc.startsWith("(Ljava/lang/Object;)")) {
      super.visitInsn(DUP2);
      mv.visitInsn(POP);
      call("reflected", "(Ljava/lang/reflect/Field;)V");
      super.visitInsn(DUP2);
      call("reflectedIn", "(Ljava/lang/reflect/Field;Ljava/lang/Object;)V");
    }
    if (name.equals("newUpdater") && owner.startsWith("java/util/concurrent/atomic/Atomic")) {
      super.visitInsn(DUP);
      call("updater", "(Ljava/lang/String;)V");
    }
    if (owner.equals("java/lang/Object") && name.equals("clone")) {
      super.visitInsn(DUP);
      check(mv, "copied");
    }
    if (name.equals("getClass") && desc.equals("()Ljava/lang/Class;")) {
      super.visitInsn(DUP);
      check(mv, "used");
    }
    boolean platform = Catalogue.isPlatform(owner);
    if (platform && programs.mayAdd() && !isNullCheck(owner, name))
      watchTables(opcode, owner, name, desc);
    if (platform) {
      if (owner.startsWith("[") && name.equals("clone")) {
        super.visitInsn(DUP);
        check(mv, "passed");
      }
      if (!isNullCheck(owner, name)) give(desc, readsInside(owner, name) ? "searched" : "given");
    }
    super.visitMethodInsn(opcode, owner, name, desc, itf);
    if (platform && isReference(Type.getReturnType(desc))) loaded();
  }

  @Override
  public void visitInvokeDynamicInsn(
      String name, String descriptor, Handle bootstrap, Object... args) {
    boolean crossing = bootstrap.getOwner().equals(Type.getInternalName(Crossings.class));
    if (crossing) give(descriptor, "passed");
    // Compilers leave equals, hashCode and toString of a record to code generated by the JDK.
    if (bootstrap.getOwner().equals("java/lang/runtime/ObjectMethods")) {
      give(descriptor, "compared");
      if (programs.mayAdd() && name.equals("equals")) {
        super.visitInsn(DUP2);
        call("equalRecords", "(Ljava/lang/Object;Ljava/lang/Object;)V");
      } else if (programs.mayAdd()) {
        super.visitInsn(DUP);
        check(mv, "wholeRecord");
      }
    } else if (programs.mayAdd() && !crossing && !isOwnLambda(bootstrap, args))
      give(descriptor, "handed");
    // A switch over types.
    if (bootstrap.getOwner().equals("java/lang/runtime/SwitchBootstraps")) give(descriptor, "used");
    for (Object arg : args)
      if (arg instanceof Handle handle && readsArrays(handle)) call("handedReader", "()V");
    super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
    if (bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory")
        && args[1] instanceof Handle method) {
      Type functional = Type.getReturnType(descriptor);
      mv.visitLdcInsn(
          lambdas.number(
              new Lambdas.Site(
                  self.replace('/', '.'),
                  functional.getClassName(),
                  new MethodRef(
                      method.getOwner().replace('/', '.'), method.getName(), method.getDesc()),
                  !descriptor.startsWith("()"))));
      call("madeLambda", "(Ljava/lang/Object;I)Ljava/lang/Object;");
      mv.visitTypeInsn(CHECKCAST, functional.getInternalName());
    }
    if (crossing && isReference(Type.getReturnType(descriptor))) loaded();
  }

  /** A lambda that only application code will look into. */
  private static boolean isOwnLambda(Handle bootstrap, Object... args) {
    return bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory")
        && args[1] instanceof Handle method
        && !Catalogue.isPlatform(method.getOwner());
  }

  /** Tells which object of the JDK gets a call, with which key, and all that is given to it. */
  private void watchTables(int opcode, String owner, String name, String descriptor) {
    if (opcode == INVOKESTATIC || opcode == INVOKESPECIAL || !mayBeTable(owner)) {
      give(descriptor, "handed");
      return;
    }
    Type[] types = Type.getArgumentTypes(descriptor);
    int next = free;
    int[] variables = new int[types.length];
    for (int i = types.length - 1; i >= 0; i--) {
      super.visitVarInsn(types[i].getOpcode(ISTORE), next);
      variables[i] = next;
      next += types[i].getSize();
    }
    super.visitInsn(DUP);
    if (types.length > 0 && isReference(types[0])) mv.visitVarInsn(ALOAD, variables[0]);
    else mv.visitInsn(ACONST_NULL);
    mv.visitLdcInsn(name);
    call("called", "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)V");
    for (int i = 0; i < types.length; i++) {
      mv.visitVarInsn(types[i].getOpcode(ILOAD), variables[i]);
      if (mayHold(types[i], "handed")) {
        mv.visitInsn(DUP);
        check(mv, "handed");
      }
    }
  }

  private static boolean mayBeTable(String owner) {
    return owner.equals("java/lang/Object")
        || owner.equals("java/lang/Iterable")
        || owner.startsWith("java/util/");
  }

  @Override
  public void visitTypeInsn(int opcode, String type) {
    if ((opcode == CHECKCAST || opcode == INSTANCEOF) && !type.startsWith("[")) {
      super.visitInsn(DUP);
      mv.visitLdcInsn(type.replace('/', '.'));
      call("typed", "(Ljava/lang/Object;Ljava/lang/String;)V");
    }
    super.visitTypeInsn(opcode, type);
  }

  private static boolean isNullCheck(String owner, String name) {
    return owner.equals("java/util/Objects")
        && (name.startsWith("requireNonNull") || name.equals("isNull") || name.equals("nonNull"));
  }

  /**
   * Methods of the JDK that look into application objects or nested arrays without calling them.
   */
  private static boolean readsInside(String owner, String name) {
    return switch (owner) {
      case "java/util/Arrays", "java/util/Objects" -> name.startsWith("deep");
      case "java/io/ObjectOutputStream",
          "java/io/ObjectOutput",
          "java/rmi/MarshalledObject",
          "java/security/SignedObject",
          "javax/crypto/SealedObject" ->
          true;
      // Hands the field to a function.
      case "java/util/concurrent/atomic/AtomicReferenceFieldUpdater" ->
          name.contains("Update") || name.contains("Accumulate") || name.endsWith("AndGet");
      default -> false;
    };
  }

  private static boolean readsArrays(Handle method) {
    if (!Catalogue.isPlatform(method.getOwner()) || !method.getDesc().startsWith("(")) return false;
    if (method.getOwner().startsWith("[") || readsInside(method.getOwner(), method.getName()))
      return true;
    for (Type type : Type.getArgumentTypes(method.getDesc()))
      if (type.getSort() == Type.ARRAY && mayHold(type, "passed")) return true;
    return false;
  }

  /** Checks the arguments on the stack that may lead JDK code to a gap. */
  private void give(String descriptor, String check) {
    Type[] types = Type.getArgumentTypes(descriptor);
    int from = 0;
    while (from < types.length && !mayHold(types[from], check)) from++;
    Map<Integer, Integer> variables = new HashMap<>();
    int next = free;
    for (int i = types.length - 1; i >= from; i--) {
      super.visitVarInsn(types[i].getOpcode(ISTORE), next);
      variables.put(i, next);
      next += types[i].getSize();
    }
    for (int i = from; i < types.length; i++) {
      Integer variable = variables.get(i);
      if (variable == null) throw new IllegalStateException("Lost argument");
      mv.visitVarInsn(types[i].getOpcode(ILOAD), variable);
      if (mayHold(types[i], check)) {
        mv.visitInsn(DUP);
        check(mv, check);
      }
    }
  }

  private static boolean mayHold(Type type, String check) {
    if (check.equals("compared") || check.equals("used")) return isReference(type);
    if (check.equals("handed"))
      return type.getSort() == Type.OBJECT
          && !type.getDescriptor().equals("Ljava/lang/String;")
          && !type.getDescriptor().equals("Ljava/lang/Class;");
    if (type.getSort() == Type.ARRAY)
      return type.getDimensions() > 1 || type.getElementType().getSort() == Type.OBJECT;
    return switch (type.getDescriptor()) {
      case "Ljava/lang/Object;", "Ljava/lang/Cloneable;", "Ljava/io/Serializable;" -> true;
      // Resources have the types of interfaces only.
      default ->
          check.equals("given")
              && type.getSort() == Type.OBJECT
              && Catalogue.isInterface(type.getInternalName());
    };
  }

  private static boolean isReference(Type type) {
    return type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY;
  }
}
