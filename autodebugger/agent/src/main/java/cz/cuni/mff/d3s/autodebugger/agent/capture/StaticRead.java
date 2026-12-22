package cz.cuni.mff.d3s.autodebugger.agent.capture;

import org.jspecify.annotations.Nullable;

/** A static field named by an instruction; {@code owner} may be a subclass of the declarer. */
public record StaticRead(String owner, String name, char kind) {

  /**
   * Finds the field as code of {@code context} would, without loading or initialising anything.
   * Null means its class has not been initialised, so the field has no state yet.
   */
  @Nullable Slot resolve(Class<?> context, Shapes shapes) {
    Class<?> holder = owner.equals(context.getName()) ? context : loaded(context.getClassLoader());
    if (holder == null) {
      return null;
    }
    for (Slot slot : shapes.of(holder).statics) {
      if (slot.name().equals(name) && slot.kind() == kind) {
        // The context class is running, so it has state even while its initialiser is.
        boolean hasState = slot.owner() == context || !Memory.uninitialised(slot.owner());
        return hasState ? slot : null;
      }
    }
    return null;
  }

  private @Nullable Class<?> loaded(@Nullable ClassLoader from) {
    for (ClassLoader loader = from; loader != null; loader = loader.getParent()) {
      Class<?> found = Memory.loaded(loader, owner);
      if (found != null) {
        return found;
      }
    }
    return null;
  }
}
