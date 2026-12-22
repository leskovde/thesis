package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;
import org.jspecify.annotations.Nullable;

/** Redirects calls to native boundary methods to their stand-ins in {@link Bridge}. */
final class NativeCalls {
  /** Constant pool tag of a method of a class. */
  private static final int METHOD_REFERENCE = 10;

  static final String BRIDGE = Type.getInternalName(Bridge.class);

  /** Method (owner.name+descriptor) to the descriptor of its static stand-in. */
  private static final Map<String, String> STAND_INS = new HashMap<>();

  private static final Set<String> NAMES = new HashSet<>();

  static {
    for (BoundaryMethod method : JdkBoundary.methods()) {
      if (method.isNative()) {
        String owner = method.owner().replace('.', '/');
        String descriptor = method.descriptor();
        boolean isStatic = method.owner().equals("java.lang.System");
        STAND_INS.put(
            owner + "." + method.name() + descriptor,
            isStatic ? descriptor : "(L" + owner + ";" + descriptor.substring(1));
        NAMES.add(method.name());
      }
    }
  }

  private NativeCalls() {}

  /** The descriptor of the stand-in, or null when the method is not redirected. */
  static @Nullable String standIn(String owner, String name, String descriptor) {
    return NAMES.contains(name) ? STAND_INS.get(owner + "." + name + descriptor) : null;
  }

  /** Redirects a method reference such as {@code System::nanoTime}. */
  static Object redirect(Object constant) {
    if (constant instanceof Handle handle) {
      String descriptor = standIn(handle.getOwner(), handle.getName(), handle.getDesc());
      if (descriptor != null) {
        return new Handle(
            Opcodes.H_INVOKESTATIC, BRIDGE, handle.getName(), descriptor, /* isInterface= */ false);
      }
    }
    return constant;
  }

  /** Looks for such calls in the constant pool only, which is quick enough for every class. */
  static boolean areIn(ClassReader reader) {
    char[] buffer = new char[reader.getMaxStringLength()];
    for (int i = 1; i < reader.getItemCount(); i++) {
      int at = reader.getItem(i);
      if (at == 0 || reader.readByte(at - 1) != METHOD_REFERENCE) {
        continue;
      }
      int nameAndType = reader.getItem(reader.readUnsignedShort(at + 2));
      String name = reader.readUTF8(nameAndType, buffer);
      if (name != null
          && NAMES.contains(name)
          && standIn(reader.readClass(at, buffer), name, reader.readUTF8(nameAndType + 2, buffer))
              != null) {
        return true;
      }
    }
    return false;
  }
}
