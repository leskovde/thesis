package cz.cuni.mff.d3s.autodebugger.agent.target;

import java.util.Arrays;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;
import org.jspecify.annotations.Nullable;

/**
 * Wraps one method body, constructors included:
 *
 * <pre>
 *   call = null; if (Bridge.wants(site)) call = Bridge.enter(site, this, arguments);
 *   try { body, with Bridge.returned(result, this, call) before every return }
 *   catch (Throwable t) { Bridge.threw(t, this, call); throw t; }
 * </pre>
 *
 * <p>In a constructor {@code this} may not be touched before {@code super(...)} returns, so there
 * the handler is split in two and the first half reports no object. The call of {@code super(...)}
 * itself cannot be covered, because the JVM's verifier rejects every handler around it. The
 * recorder is told when that call begins and ends, and sees its exceptions in the constructors of
 * the superclasses, which are wrapped too.
 *
 * <p>Stack map frames are extended by hand rather than recomputed, because recomputing them would
 * load application classes.
 */
final class MethodRewriter extends MethodVisitor {
  private static final String OBJECT = "java/lang/Object";
  private static final String THROWABLE = "java/lang/Throwable";

  /** Class file version from which stack maps are used. */
  private static final int FRAMES_SINCE = 50;

  private final String owner;
  private final ClassOutline.Method method;
  private final int site;
  private final boolean redirectNatives;
  private final boolean needsFrames;
  private final int callSlot;
  private final ClassOutline.ConstructorScan scan = new ClassOutline.ConstructorScan();
  private final Label start = new Label();
  private final Label beforeSuper = new Label();
  private final Label initialised = new Label();
  private boolean isInitialised;

  /**
   * @param site number to report calls under, or 0 to leave the body unwrapped
   */
  MethodRewriter(
      MethodVisitor next,
      String owner,
      ClassOutline outline,
      ClassOutline.Method method,
      int site,
      boolean redirectNatives) {
    super(Opcodes.ASM9, next);
    this.owner = owner;
    this.method = method;
    this.site = site;
    this.redirectNatives = redirectNatives;
    this.needsFrames = outline.majorVersion() >= FRAMES_SINCE;
    this.callSlot = method.maxLocals;
    this.isInitialised = !method.isConstructor();
  }

  private boolean isStatic() {
    return method.is(Opcodes.ACC_STATIC);
  }

  @Override
  public void visitCode() {
    super.visitCode();
    if (site == 0) {
      return;
    }
    super.visitInsn(Opcodes.ACONST_NULL);
    super.visitVarInsn(Opcodes.ASTORE, callSlot);
    super.visitLdcInsn(site);
    bridge("wants", "(I)Z");
    Label body = new Label();
    super.visitJumpInsn(Opcodes.IFEQ, body);
    super.visitLdcInsn(site);
    pushSelf();
    pushArguments();
    bridge("enter", "(IL" + OBJECT + ";[L" + OBJECT + ";)L" + OBJECT + ";");
    super.visitVarInsn(Opcodes.ASTORE, callSlot);
    super.visitLabel(body);
    if (needsFrames) {
      Object[] locals = entryLocals();
      super.visitFrame(Opcodes.F_NEW, locals.length, locals, 0, new Object[0]);
    }
    super.visitLabel(start);
    // Keeps this frame apart from one that the body may have at its first instruction.
    super.visitInsn(Opcodes.NOP);
  }

  @Override
  public void visitInsn(int opcode) {
    if (site != 0 && opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN) {
      Type result = Type.getReturnType(method.descriptor);
      if (opcode == Opcodes.RETURN) {
        super.visitInsn(Opcodes.ACONST_NULL);
      } else {
        super.visitInsn(result.getSize() == 2 ? Opcodes.DUP2 : Opcodes.DUP);
        box(result);
      }
      reportExit("returned", OBJECT);
    }
    super.visitInsn(opcode);
  }

  @Override
  public void visitTypeInsn(int opcode, String type) {
    scan.sawType(opcode);
    super.visitTypeInsn(opcode, type);
  }

  @Override
  public void visitMethodInsn(
      int opcode, String target, String name, String descriptor, boolean isInterface) {
    String standIn = redirectNatives ? NativeCalls.standIn(target, name, descriptor) : null;
    if (standIn != null) {
      bridge(name, standIn);
      return;
    }
    if (site == 0 || isInitialised || !scan.isInitialisation(opcode, name)) {
      super.visitMethodInsn(opcode, target, name, descriptor, isInterface);
      return;
    }
    isInitialised = true;
    super.visitVarInsn(Opcodes.ALOAD, callSlot);
    super.visitLdcInsn(target.replace('/', '.'));
    bridge("beforeSuper", "(L" + OBJECT + ";Ljava/lang/String;)V");
    super.visitLabel(beforeSuper);
    super.visitMethodInsn(opcode, target, name, descriptor, isInterface);
    super.visitLabel(initialised);
    super.visitVarInsn(Opcodes.ALOAD, callSlot);
    bridge("afterSuper", "(L" + OBJECT + ";)V");
  }

  @Override
  public void visitInvokeDynamicInsn(
      String name, String descriptor, Handle bootstrap, Object... arguments) {
    Object[] constants = arguments;
    if (redirectNatives && bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory")) {
      constants = Arrays.stream(arguments).map(NativeCalls::redirect).toArray();
    }
    super.visitInvokeDynamicInsn(name, descriptor, bootstrap, constants);
  }

  @Override
  public void visitFrame(
      int type, int localCount, Object[] locals, int stackCount, Object[] stack) {
    if (site == 0) {
      super.visitFrame(type, localCount, locals, stackCount, stack);
      return;
    }
    Object[] extended = withCall(Arrays.copyOf(locals, localCount));
    super.visitFrame(Opcodes.F_NEW, extended.length, extended, stackCount, stack);
  }

  @Override
  public void visitMaxs(int maxStack, int maxLocals) {
    if (site != 0) {
      Label end = new Label();
      super.visitLabel(end);
      if (method.isConstructor()) {
        handler(start, beforeSuper, Opcodes.UNINITIALIZED_THIS);
        handler(initialised, end, owner);
      } else {
        handler(start, end, null);
      }
    }
    super.visitMaxs(maxStack, maxLocals);
  }

  /**
   * Adds a handler that reports and rethrows. Visited last, so that the method's own handlers keep
   * precedence.
   *
   * @param self frame type of slot 0 in a constructor, else null
   */
  private void handler(Label from, Label to, @Nullable Object self) {
    Label handler = new Label();
    super.visitTryCatchBlock(from, to, handler, THROWABLE);
    super.visitLabel(handler);
    if (needsFrames) {
      // Other variables may have changed type in the body, so only what is used is claimed.
      Object[] locals = withCall(self == null ? new Object[0] : new Object[] {self});
      super.visitFrame(Opcodes.F_NEW, locals.length, locals, 1, new Object[] {THROWABLE});
    }
    super.visitInsn(Opcodes.DUP);
    if (self instanceof String) {
      super.visitVarInsn(Opcodes.ALOAD, 0);
    } else {
      super.visitInsn(Opcodes.ACONST_NULL);
    }
    super.visitVarInsn(Opcodes.ALOAD, callSlot);
    bridge("threw", "(L" + THROWABLE + ";L" + OBJECT + ";L" + OBJECT + ";)V");
    super.visitInsn(Opcodes.ATHROW);
  }

  /** Expects the outcome on the stack. Only constructors have an object to add at exit. */
  private void reportExit(String how, String outcome) {
    if (method.isConstructor()) {
      super.visitVarInsn(Opcodes.ALOAD, 0);
    } else {
      super.visitInsn(Opcodes.ACONST_NULL);
    }
    super.visitVarInsn(Opcodes.ALOAD, callSlot);
    bridge(how, "(L" + outcome + ";L" + OBJECT + ";L" + OBJECT + ";)V");
  }

  private void pushSelf() {
    if (isStatic() || method.isConstructor()) {
      super.visitInsn(Opcodes.ACONST_NULL);
    } else {
      super.visitVarInsn(Opcodes.ALOAD, 0);
    }
  }

  private void pushArguments() {
    Type[] types = Type.getArgumentTypes(method.descriptor);
    super.visitLdcInsn(types.length);
    super.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT);
    int slot = isStatic() ? 0 : 1;
    for (int i = 0; i < types.length; i++) {
      super.visitInsn(Opcodes.DUP);
      super.visitLdcInsn(i);
      super.visitVarInsn(types[i].getOpcode(Opcodes.ILOAD), slot);
      box(types[i]);
      super.visitInsn(Opcodes.AASTORE);
      slot += types[i].getSize();
    }
  }

  private void box(Type type) {
    String box =
        switch (type.getSort()) {
          case Type.BOOLEAN -> "java/lang/Boolean";
          case Type.BYTE -> "java/lang/Byte";
          case Type.SHORT -> "java/lang/Short";
          case Type.CHAR -> "java/lang/Character";
          case Type.INT -> "java/lang/Integer";
          case Type.LONG -> "java/lang/Long";
          case Type.FLOAT -> "java/lang/Float";
          case Type.DOUBLE -> "java/lang/Double";
          default -> null;
        };
    if (box != null) {
      super.visitMethodInsn(
          Opcodes.INVOKESTATIC,
          box,
          "valueOf",
          "(" + type.getDescriptor() + ")L" + box + ";",
          /* isInterface= */ false);
    }
  }

  private void bridge(String name, String descriptor) {
    super.visitMethodInsn(
        Opcodes.INVOKESTATIC, NativeCalls.BRIDGE, name, descriptor, /* isInterface= */ false);
  }

  private Object[] entryLocals() {
    Type[] types = Type.getArgumentTypes(method.descriptor);
    int first = isStatic() ? 0 : 1;
    Object[] locals = new Object[first + types.length];
    if (first == 1) {
      locals[0] = method.isConstructor() ? Opcodes.UNINITIALIZED_THIS : owner;
    }
    for (int i = 0; i < types.length; i++) {
      locals[first + i] = frameType(types[i]);
    }
    return withCall(locals);
  }

  private static Object frameType(Type type) {
    return switch (type.getSort()) {
      case Type.BOOLEAN, Type.BYTE, Type.SHORT, Type.CHAR, Type.INT -> Opcodes.INTEGER;
      case Type.LONG -> Opcodes.LONG;
      case Type.FLOAT -> Opcodes.FLOAT;
      case Type.DOUBLE -> Opcodes.DOUBLE;
      default -> type.getInternalName();
    };
  }

  /** Pads the variables of a frame up to the added slot and appends it. */
  private Object[] withCall(Object[] locals) {
    int used = 0;
    for (Object local : locals) {
      used += Opcodes.LONG.equals(local) || Opcodes.DOUBLE.equals(local) ? 2 : 1;
    }
    int padding = callSlot - used;
    Object[] extended = Arrays.copyOf(locals, locals.length + padding + 1);
    Arrays.fill(extended, locals.length, locals.length + padding, Opcodes.TOP);
    extended[extended.length - 1] = OBJECT;
    return extended;
  }
}
