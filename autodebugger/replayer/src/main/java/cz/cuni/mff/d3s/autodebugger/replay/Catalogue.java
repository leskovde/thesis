package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Expand the catalogue against the worker's JDK once, without initializing target classes. */
final class Catalogue {
  private record Signature(String name, String descriptor) {}

  private static final Set<MethodRef> EXACT = new HashSet<>();
  private static final Set<String> CONSTRUCTORS = new HashSet<>(JdkBoundary.handles());
  private static final Map<Signature, List<Class<?>>> RECEIVERS = new HashMap<>();

  static {
    try {
      for (BoundaryMethod entry : JdkBoundary.methods()) {
        Class<?> owner = Class.forName(entry.owner(), false, ClassLoader.getPlatformClassLoader());
        if (entry.name().equals("<init>")) {
          // Other overloads can delegate to the catalogued constructor inside the JDK.
          CONSTRUCTORS.add(entry.owner());
          continue;
        }
        boolean implementations = entry.reach() == BoundaryMethod.Reach.IMPLEMENTATIONS;
        for (Method method : implementations ? owner.getMethods() : owner.getDeclaredMethods()) {
          String descriptor =
              MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                  .descriptorString();
          if (!entry.names(method.getName(), descriptor)
              || (!implementations && Modifier.isAbstract(method.getModifiers()))) continue;
          EXACT.add(new MethodRef(entry.owner(), method.getName(), descriptor));
          if (!Modifier.isStatic(method.getModifiers()))
            RECEIVERS
                .computeIfAbsent(
                    new Signature(method.getName(), descriptor), k -> new ArrayList<>())
                .add(owner);
        }
      }
    } catch (ClassNotFoundException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  private static final Map<String, Boolean> PLATFORM =
      new java.util.concurrent.ConcurrentHashMap<>();

  private Catalogue() {}

  static boolean isPlatform(Class<?> type) {
    ClassLoader loader = type.getClassLoader();
    return loader == null || loader == ClassLoader.getPlatformClassLoader();
  }

  /** Whether code of this class (an internal name) is the JDK's, and so without gap checks. */
  static boolean isPlatform(String owner) {
    if (owner.startsWith("[")) return true;
    return PLATFORM.computeIfAbsent(
        owner,
        name -> {
          try {
            Class.forName(name.replace('/', '.'), false, ClassLoader.getPlatformClassLoader());
            return true;
          } catch (ClassNotFoundException application) {
            return false;
          }
        });
  }

  private static final Map<String, Boolean> INTERFACES =
      new java.util.concurrent.ConcurrentHashMap<>();

  /** Whether this class of the JDK (an internal name) is an interface. */
  static boolean isInterface(String type) {
    return INTERFACES.computeIfAbsent(
        type,
        name -> {
          try {
            return Class.forName(
                    name.replace('/', '.'), false, ClassLoader.getPlatformClassLoader())
                .isInterface();
          } catch (ClassNotFoundException application) {
            return true;
          }
        });
  }

  static boolean direct(MethodRef ref) {
    return EXACT.contains(ref)
        || (ref.isConstructor() && CONSTRUCTORS.contains(ref.className()))
        || (ref.className().equals("java.util.GregorianCalendar")
            && ref.isConstructor()
            && !ref.descriptor().startsWith("(I"))
        || (ref.className().equals("java.util.Calendar") && ref.name().equals("getInstance"));
  }

  static boolean virtual(MethodRef ref) {
    return RECEIVERS.containsKey(new Signature(ref.name(), ref.descriptor()));
  }

  // A symbol such as InputStream.read may dispatch to a boundary or an in-memory stream.
  static @Nullable MethodRef resolve(MethodRef ref, Class<?> receiver) {
    var owners = RECEIVERS.get(new Signature(ref.name(), ref.descriptor()));
    if (owners == null) return null;
    for (Class<?> owner : owners)
      if (owner.isAssignableFrom(receiver))
        return new MethodRef(owner.getName(), ref.name(), ref.descriptor());
    return null;
  }
}
