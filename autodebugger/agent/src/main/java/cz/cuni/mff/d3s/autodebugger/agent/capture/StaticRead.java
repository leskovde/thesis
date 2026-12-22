package cz.cuni.mff.d3s.autodebugger.agent.capture;

import org.jspecify.annotations.Nullable;

/**
 * A static field named by an instruction or by the user; {@code owner} may be a subclass of the
 * declarer.
 */
public record StaticRead(String owner, String name, char kind) {
  /** The user names no type. */
  private static final char ANY = '*';

  public static StaticRead requested(String owner, String name) {
    return new StaticRead(owner, name, ANY);
  }

  public boolean isRequested() {
    return kind == ANY;
  }

  /**
   * Whether the class has given the field a value.
   *
   * @throws IllegalArgumentException if the field can never be part of a state
   */
  public static boolean hasValue(Class<?> holder, String name, Shapes shapes) {
    for (Slot slot : shapes.of(holder).statics) {
      if (slot.name().equals(name)) {
        if (Shape.isPlatform(slot.owner())) {
          throw new IllegalArgumentException(slot.owner().getName() + " belongs to the JDK");
        }
        return !Memory.uninitialised(slot.owner());
      }
    }
    throw new IllegalArgumentException(holder.getName() + " has no static field " + name);
  }

  /** Why {@link #resolve} found nothing. */
  public String absence(@Nullable Class<?> context, Shapes shapes) {
    Class<?> holder = context == null ? null : loaded(context.getClassLoader());
    if (holder == null) {
      return "no such class was loaded where the method could see it";
    }
    try {
      return hasValue(holder, name, shapes)
          ? "its class was being initialised"
          : "its class was not initialised";
    } catch (IllegalArgumentException e) {
      return "" + e.getMessage();
    }
  }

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
      if (slot.name().equals(name)
          && (slot.kind() == kind || (kind == ANY && !Shape.isPlatform(slot.owner())))) {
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
