package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;
import net.bytebuddy.jar.asm.*;
import org.jspecify.annotations.Nullable;

/**
 * Recognises what javac writes for a record if nobody writes it by hand: accessors that return
 * their field, and {@code equals}, {@code hashCode} and {@code toString} over all components. The
 * constructor is not among them. It runs whenever the program makes such a record.
 */
final class GeneratedCode extends MethodVisitor {
  private static final Set<String> OBJECT_METHODS =
      Set.of("equals(Ljava/lang/Object;)Z", "hashCode()I", "toString()Ljava/lang/String;");
  private static final Handle BOOTSTRAP =
      new Handle(
          Opcodes.H_INVOKESTATIC,
          "java/lang/runtime/ObjectMethods",
          "bootstrap",
          "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
              + "Ljava/lang/invoke/TypeDescriptor;Ljava/lang/Class;Ljava/lang/String;"
              + "[Ljava/lang/invoke/MethodHandle;)Ljava/lang/Object;",
          false);

  /**
   * The access flags and every instruction. Those that never occur in such code have no operands.
   */
  final List<String> seen = new ArrayList<>();

  GeneratedCode(int access, MethodVisitor writer) {
    super(Opcodes.ASM9, writer);
    seen.add("access " + access);
  }

  /** The only code of this method that counts as generated. Empty if there is none. */
  static List<String> expected(String owner, Map<String, String> components, MethodRef method) {
    String name = method.name(), descriptor = method.descriptor();
    List<String> code = new ArrayList<>();
    if (OBJECT_METHODS.contains(name + descriptor)) {
      code.add("access " + (Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL));
      code.add(load(0));
      if (name.equals("equals")) code.add(load(1));
      List<Object> arguments = new ArrayList<>();
      arguments.add(Type.getObjectType(owner));
      arguments.add(String.join(";", components.keySet()));
      components.forEach(
          (field, type) ->
              arguments.add(new Handle(Opcodes.H_GETFIELD, owner, field, type, false)));
      code.add(dynamic(name, "(L" + owner + ";" + descriptor.substring(1), BOOTSTRAP, arguments));
      code.add("" + Type.getReturnType(descriptor).getOpcode(Opcodes.IRETURN));
      return code;
    }
    String type = components.get(name);
    if (type == null || !descriptor.equals("()" + type)) return List.of();
    code.add("access " + Opcodes.ACC_PUBLIC);
    code.add(load(0));
    code.add(field(Opcodes.GETFIELD, owner, name, type));
    code.add("" + Type.getType(type).getOpcode(Opcodes.IRETURN));
    return code;
  }

  private static String load(int variable) {
    return Opcodes.ALOAD + " " + variable;
  }

  private static String field(int opcode, String owner, String name, String type) {
    return opcode + " " + owner + "." + name + " " + type;
  }

  private static String dynamic(
      String name, String type, Handle bootstrap, List<Object> arguments) {
    return "dynamic " + name + type + " " + bootstrap + " " + arguments;
  }

  @Override
  public void visitInsn(int opcode) {
    seen.add("" + opcode);
    super.visitInsn(opcode);
  }

  @Override
  public void visitVarInsn(int opcode, int variable) {
    seen.add(opcode + " " + variable);
    super.visitVarInsn(opcode, variable);
  }

  @Override
  public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
    seen.add(field(opcode, owner, name, descriptor));
    super.visitFieldInsn(opcode, owner, name, descriptor);
  }

  @Override
  public void visitInvokeDynamicInsn(
      String name, String descriptor, Handle bootstrap, Object... arguments) {
    seen.add(dynamic(name, descriptor, bootstrap, List.of(arguments)));
    super.visitInvokeDynamicInsn(name, descriptor, bootstrap, arguments);
  }

  @Override
  public void visitIntInsn(int opcode, int operand) {
    seen.add("other");
    super.visitIntInsn(opcode, operand);
  }

  @Override
  public void visitTypeInsn(int opcode, String type) {
    seen.add("other");
    super.visitTypeInsn(opcode, type);
  }

  @Override
  public void visitMethodInsn(
      int opcode, String owner, String name, String descriptor, boolean isInterface) {
    seen.add("other");
    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
  }

  @Override
  public void visitJumpInsn(int opcode, Label label) {
    seen.add("other");
    super.visitJumpInsn(opcode, label);
  }

  @Override
  public void visitLdcInsn(Object value) {
    seen.add("other");
    super.visitLdcInsn(value);
  }

  @Override
  public void visitIincInsn(int variable, int increment) {
    seen.add("other");
    super.visitIincInsn(variable, increment);
  }

  @Override
  public void visitTableSwitchInsn(int min, int max, Label other, Label... labels) {
    seen.add("other");
    super.visitTableSwitchInsn(min, max, other, labels);
  }

  @Override
  public void visitLookupSwitchInsn(Label other, int[] keys, Label[] labels) {
    seen.add("other");
    super.visitLookupSwitchInsn(other, keys, labels);
  }

  @Override
  public void visitMultiANewArrayInsn(String descriptor, int dimensions) {
    seen.add("other");
    super.visitMultiANewArrayInsn(descriptor, dimensions);
  }

  @Override
  public void visitTryCatchBlock(Label start, Label end, Label handler, @Nullable String type) {
    seen.add("other");
    super.visitTryCatchBlock(start, end, handler, type);
  }
}
