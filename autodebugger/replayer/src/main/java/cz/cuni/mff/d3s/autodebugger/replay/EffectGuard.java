package cz.cuni.mff.d3s.autodebugger.replay;

import java.io.FilePermission;
import java.net.SocketPermission;
import java.security.Permission;
import org.jspecify.annotations.Nullable;

/**
 * Backstop for indirect effects (including JDK code outside our loader). Keep failures sticky even
 * if the application catches SecurityException. This is not a sandbox for hostile code.
 */
// Only installed in our JDK 17/21 subprocess. An unavailable guard must stop the worker.
@SuppressWarnings("removal")
final class EffectGuard extends SecurityManager {
  private volatile @Nullable String denied;

  static EffectGuard install() {
    EffectGuard guard = new EffectGuard();
    System.setSecurityManager(guard);
    return guard;
  }

  @Override
  public void checkPermission(Permission permission) {
    if (permission instanceof FilePermission) {
      String actions = permission.getActions();
      if (actions.contains("write") || actions.contains("delete") || actions.contains("execute"))
        block(permission);
    } else if (permission instanceof SocketPermission) block(permission);
    else if (permission instanceof RuntimePermission) {
      String name = permission.getName();
      if (name.startsWith("exitVM")
          || name.equals("setSecurityManager")
          || name.equals("setIO")
          || name.equals("shutdownHooks")) block(permission);
    }
  }

  private void block(Permission permission) {
    String message = "Blocked effect " + permission;
    denied = message;
    throw new SecurityException(message);
  }

  /** The replay that was denied something will be done again. */
  void forget() {
    denied = null;
  }

  Observation check(Observation observation) {
    String message = denied;
    denied = null;
    return message == null
        ? observation
        : new Observation.NotComparable(message, observation.policy());
  }
}
