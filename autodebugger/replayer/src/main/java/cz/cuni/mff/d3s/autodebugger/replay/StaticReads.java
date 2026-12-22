package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Decides whether a replay may read an application static. The record has its value, or the
 * replayed call wrote it, or a fresh JVM must compute the same value.
 */
final class StaticReads {
  private static final StackWalker STACK =
      StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

  private static final class Site {
    final String owner;
    final String name;
    final String descriptor;
    volatile boolean settled;

    Site(String owner, String name, String descriptor) {
      this.owner = owner;
      this.name = name;
      this.descriptor = descriptor;
    }
  }

  private final ClassLoader application;
  private final Gaps gaps;
  private volatile Site[] sites = new Site[64];
  private final Map<String, Integer> numbers = new HashMap<>();
  private final Set<Field> known = ConcurrentHashMap.newKeySet();
  private final Set<Class<?>> tainted = ConcurrentHashMap.newKeySet();

  /** Class initialisers that have started and not returned. One that threw counts forever. */
  final AtomicInteger initializers = new AtomicInteger();

  StaticReads(ClassLoader application, Gaps gaps) {
    this.application = application;
    this.gaps = gaps;
  }

  /** Numbers a field while its reader is being loaded. */
  synchronized int number(String owner, String name, String descriptor) {
    return numbers.computeIfAbsent(
        owner + "." + name + ":" + descriptor,
        key -> {
          int number = numbers.size();
          if (number == sites.length) sites = Arrays.copyOf(sites, number * 2);
          sites[number] = new Site(owner.replace('/', '.'), name, descriptor);
          return number;
        });
  }

  void recorded(Collection<Field> fields) {
    known.addAll(fields);
  }

  /** The application classes whose initialisers are running on this thread. */
  Set<Class<?>> initializing() {
    if (initializers.get() == 0) return Set.of();
    return STACK.walk(
        frames ->
            frames
                .filter(frame -> frame.getMethodName().equals("<clinit>"))
                .<Class<?>>map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type.getClassLoader() == application)
                .collect(Collectors.toSet()));
  }

  void read(int number) {
    Site site = sites[number];
    if (site.settled && initializers.get() == 0) return;
    Field field = resolve(site);
    if (field == null)
      throw gaps.touch(new Gap.MissingStatic(site.owner, site.name), "Cannot find");
    site.settled = read(field);
  }

  void wrote(int number) {
    Site site = sites[number];
    if (site.settled) return;
    Field field = resolve(site);
    // An initialiser may have run long before the recorded call, and others may have written since.
    if (field == null || !initializing().isEmpty()) return;
    known.add(field);
    site.settled = true;
  }

  void reflected(Field field) {
    if (Modifier.isStatic(field.getModifiers())) read(field);
  }

  void named(Class<?> owner, String name, Class<?> type) {
    Field field = find(owner, name, type.descriptorString());
    if (field != null) read(field);
  }

  /** Returns true if every later read outside initialisers is fine, too. */
  private boolean read(Field field) {
    Class<?> owner = field.getDeclaringClass();
    if (owner.getClassLoader() != application) return true;
    Set<Class<?>> initializing = initializing();
    if (initializing.contains(owner)) return false;
    boolean constant = !tainted.contains(owner) && Constants.isConstant(field);
    if (constant) return true;
    if (!initializing.isEmpty()) {
      // The initialiser ran at an unknown time in the recorded JVM, so the value it saw then is
      // unknown even if the record has the current one. Its results are as unknown.
      tainted.addAll(initializing);
      return false;
    }
    if (known.contains(field)) return true;
    throw gaps.touch(
        new Gap.MissingStatic(owner.getName(), field.getName()), "Read a static not recorded:");
  }

  private @Nullable Field resolve(Site site) {
    try {
      Class<?> owner = Class.forName(site.owner, false, application);
      return find(owner, site.name, site.descriptor);
    } catch (ClassNotFoundException | LinkageError e) {
      return null;
    }
  }

  /** Field resolution of the JVM specification: the class, its interfaces, its superclass. */
  private static @Nullable Field find(@Nullable Class<?> type, String name, String descriptor) {
    if (type == null) return null;
    for (Field field : type.getDeclaredFields())
      if (field.getName().equals(name) && field.getType().descriptorString().equals(descriptor))
        return field;
    for (Class<?> parent : type.getInterfaces()) {
      Field field = find(parent, name, descriptor);
      if (field != null) return field;
    }
    return find(type.getSuperclass(), name, descriptor);
  }
}
