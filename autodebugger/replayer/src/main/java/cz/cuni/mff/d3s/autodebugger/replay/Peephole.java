package cz.cuni.mff.d3s.autodebugger.replay;

import net.bytebuddy.jar.asm.*;

/**
 * Checks the reference that the last instruction loaded, unless the next one only compares it with
 * null. Whether a gap is null is known, so a null check reads nothing.
 */
abstract class Peephole extends MethodVisitor {
  private boolean pending;

  Peephole(MethodVisitor out) {
    super(Opcodes.ASM9, out);
  }

  /** The value on top of the stack must be checked. */
  final void loaded() {
    pending = true;
  }

  private void flush() {
    if (!pending) return;
    pending = false;
    mv.visitInsn(Opcodes.DUP);
    GapReads.check(mv, "loaded");
  }

  @Override
  public void visitJumpInsn(int opcode, Label label) {
    if (opcode == Opcodes.IFNULL || opcode == Opcodes.IFNONNULL) pending = false;
    flush();
    super.visitJumpInsn(opcode, label);
  }

  @Override
  public void visitInsn(int opcode) {
    flush();
    super.visitInsn(opcode);
  }

  @Override
  public void visitIntInsn(int opcode, int operand) {
    flush();
    super.visitIntInsn(opcode, operand);
  }

  @Override
  public void visitVarInsn(int opcode, int variable) {
    flush();
    super.visitVarInsn(opcode, variable);
  }

  @Override
  public void visitTypeInsn(int opcode, String type) {
    flush();
    super.visitTypeInsn(opcode, type);
  }

  @Override
  public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
    flush();
    super.visitFieldInsn(opcode, owner, name, descriptor);
  }

  @Override
  public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
    flush();
    super.visitMethodInsn(opcode, owner, name, desc, itf);
  }

  @Override
  public void visitInvokeDynamicInsn(
      String name, String descriptor, Handle bootstrap, Object... args) {
    flush();
    super.visitInvokeDynamicInsn(name, descriptor, bootstrap, args);
  }

  @Override
  public void visitLabel(Label label) {
    flush();
    super.visitLabel(label);
  }

  @Override
  public void visitLdcInsn(Object value) {
    flush();
    super.visitLdcInsn(value);
  }

  @Override
  public void visitIincInsn(int variable, int increment) {
    flush();
    super.visitIincInsn(variable, increment);
  }

  @Override
  public void visitTableSwitchInsn(int min, int max, Label otherwise, Label... labels) {
    flush();
    super.visitTableSwitchInsn(min, max, otherwise, labels);
  }

  @Override
  public void visitLookupSwitchInsn(Label otherwise, int[] keys, Label[] labels) {
    flush();
    super.visitLookupSwitchInsn(otherwise, keys, labels);
  }

  @Override
  public void visitMultiANewArrayInsn(String descriptor, int dimensions) {
    flush();
    super.visitMultiANewArrayInsn(descriptor, dimensions);
  }
}
