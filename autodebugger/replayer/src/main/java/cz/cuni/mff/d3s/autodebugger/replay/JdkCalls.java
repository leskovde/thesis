package cz.cuni.mff.d3s.autodebugger.replay;

import static net.bytebuddy.jar.asm.Opcodes.*;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.MethodVisitor;

/** Public JDK entry points whose actual catalogue crossing is inside java.base (JDK 17/21). */
final class JdkCalls {
  private static final String CLOCK = "java/time/Clock";
  private static final String INSTANT = "()Ljava/time/Instant;";

  private JdkCalls() {}

  static boolean adapts(MethodRef method) {
    if (method.isConstructor())
      return method.descriptor().equals("()V")
          && (method.className().equals("java.util.Random")
              || method.className().equals("java.util.Date"));
    return method.className().startsWith("java.time.") && method.name().equals("now");
  }

  static void rewrite(MethodRef method, MethodVisitor out, Handle bootstrap) {
    String owner = method.className().replace('.', '/');
    String descriptor = method.descriptor();
    if (method.isConstructor()) {
      // Keep NEW, DUP and the actual receiver (including super calls) intact.
      // Supply only deterministic arguments to the public long constructor.
      if (owner.equals("java/util/Date")) {
        out.visitInvokeDynamicInsn(
            "currentTimeMillis", "()J", bootstrap, "java.lang.System", "()J", Crossings.STATIC);
      } else {
        out.visitInvokeDynamicInsn(
            "seedUniquifier", "()J", bootstrap, "java.util.Random", "()J", Crossings.STATIC);
        out.visitInvokeDynamicInsn(
            "nanoTime", "()J", bootstrap, "java.lang.System", "()J", Crossings.STATIC);
        out.visitInsn(LXOR);
      }
      out.visitMethodInsn(INVOKESPECIAL, owner, "<init>", "(J)V", false);
      return;
    }
    if (owner.equals("java/time/Instant") && descriptor.equals(INSTANT)) {
      out.visitInvokeDynamicInsn(
          "currentInstant", INSTANT, bootstrap, "java.time.Clock", INSTANT, Crossings.STATIC);
      return;
    }
    // Resolve the original zone, consume one recorded instant, and let the JDK
    // perform calendar conversion with a fixed clock, including DST and chronology.
    if (descriptor.startsWith("()")) {
      out.visitMethodInsn(INVOKESTATIC, CLOCK, "systemDefaultZone", "()Ljava/time/Clock;", false);
    } else if (descriptor.startsWith("(Ljava/time/ZoneId;)")) {
      out.visitMethodInsn(
          INVOKESTATIC, CLOCK, "system", "(Ljava/time/ZoneId;)Ljava/time/Clock;", false);
    } else if (!descriptor.startsWith("(Ljava/time/Clock;)"))
      throw new IllegalArgumentException("Unsupported time factory " + method);
    out.visitInsn(DUP);
    out.visitInvokeDynamicInsn(
        "instant",
        "(Ljava/time/Clock;)Ljava/time/Instant;",
        bootstrap,
        "java.time.Clock",
        INSTANT,
        Crossings.DISPATCH);
    out.visitInsn(SWAP);
    out.visitMethodInsn(INVOKEVIRTUAL, CLOCK, "getZone", "()Ljava/time/ZoneId;", false);
    out.visitMethodInsn(
        INVOKESTATIC,
        CLOCK,
        "fixed",
        "(Ljava/time/Instant;Ljava/time/ZoneId;)Ljava/time/Clock;",
        false);
    out.visitMethodInsn(
        INVOKESTATIC,
        owner,
        "now",
        "(Ljava/time/Clock;)" + descriptor.substring(descriptor.indexOf(')') + 1),
        false);
  }
}
