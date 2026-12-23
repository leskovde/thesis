package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.Serializable;
import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * Lambdas of one replay. A recorded one is made again from the method behind it; one that the
 * replayed code makes is described by the place in the code that made it.
 *
 * <p>Without captured values, a place in the code makes one object and yields it every time. So a
 * recorded lambda that captured nothing must be that object, or comparing the two would give
 * another answer than in the recorded JVM. Where several places could have made it, nobody knows
 * which, and reaching one of them ends the replay.
 */
final class Lambdas {
  /** A place in application code that makes lambdas. */
  record Site(String createdIn, String functional, MethodRef implementation, boolean captures) {}

  private final Programs programs;
  private final Predicate<MethodRef> isCrossing;
  private final String recordedJava;
  private final boolean postponed;
  private final Map<HeapNode.Lambda, List<MethodRef>> code = new HashMap<>();
  private final Map<HeapNode.Lambda, String> refused = new HashMap<>();

  private final List<Site> sites = new ArrayList<>();
  private final Map<Class<?>, Site> madeBy = new HashMap<>();
  private final Map<Site, Object> single = new HashMap<>();
  private final Map<Site, Gap> unclear = new HashMap<>();
  private final IdentityHashMap<Object, Gaps.Known> restored = new IdentityHashMap<>();
  private final Map<String, Gap> ofJdk = new HashMap<>();

  /**
   * @param postponed treat every recorded lambda as a gap, to see if the call reads one at all
   * @param recordedJava the version of the recorded JVM, or an empty string
   */
  Lambdas(
      Programs programs,
      Predicate<MethodRef> isCrossing,
      String recordedJava,
      boolean postponed,
      Collection<Snapshot> graphs) {
    this.programs = programs;
    this.isCrossing = isCrossing;
    this.recordedJava = recordedJava;
    this.postponed = postponed;
    if (postponed) return;
    for (Snapshot graph : graphs)
      for (HeapNode node : graph.nodes()) if (node instanceof HeapNode.Lambda l) resolve(header(l));
  }

  static boolean areIn(Snapshot graph) {
    return graph.nodes().stream().anyMatch(HeapNode.Lambda.class::isInstance);
  }

  private static HeapNode.Lambda header(HeapNode.Lambda lambda) {
    return new HeapNode.Lambda(
        lambda.createdIn(), lambda.interfaces(), lambda.implementation(), List.of());
  }

  private void resolve(HeapNode.Lambda lambda) {
    if (code.containsKey(lambda) || refused.containsKey(lambda)) return;
    MethodRef method = lambda.implementation();
    String why = null;
    List<MethodRef> found = List.of(method);
    if (isCrossing.test(method)) why = "it calls " + method + ", which only the record can answer";
    else if (isPlatform(method.className())) {
      if (Programs.isNumbered(method) && !recordedJava.equals(Worker.JAVA))
        why = method + " is private to one build of Java, and the recorded one is " + recordedJava;
    } else {
      found = programs.replayed(method);
      if (found.isEmpty())
        why =
            programs.knowsRecorded()
                ? "this version of the program has no method with the code of " + method
                : method + " is numbered by the compiler, and the recorded program is not at hand";
    }
    if (why != null) refused.put(lambda, why);
    // The number that it had, if that still fits.
    else code.put(lambda, found.contains(method) ? first(method, found) : found);
  }

  private static List<MethodRef> first(MethodRef method, List<MethodRef> found) {
    List<MethodRef> ordered = new ArrayList<>(found);
    ordered.remove(method);
    ordered.add(0, method);
    return ordered;
  }

  private static boolean isPlatform(String type) {
    try {
      Class.forName(type, false, ClassLoader.getPlatformClassLoader());
      return true;
    } catch (ClassNotFoundException application) {
      return false;
    }
  }

  boolean isPostponed() {
    return postponed;
  }

  /** The methods behind recorded lambdas. What they captured arrives there as arguments. */
  Set<MethodRef> implementations() {
    Set<MethodRef> all = new HashSet<>();
    code.values().forEach(all::addAll);
    return all;
  }

  /** Why a recorded lambda cannot be made again, if so. */
  Optional<String> refusal(HeapNode.Lambda lambda) {
    return Optional.ofNullable(refused.get(header(lambda)));
  }

  /**
   * Whether captured values go straight to a method of the application, where every use of a gap is
   * noticed. An overridden method may be one of the JDK.
   */
  boolean passesToApplication(HeapNode.Lambda lambda, Restore restore) {
    if (postponed) return true;
    List<MethodRef> found = code.get(header(lambda));
    if (found == null || isPlatform(found.get(0).className())) return false;
    MethodRef method = found.get(0);
    try {
      for (Method each : restore.type(method.className()).getDeclaredMethods())
        if (isMethod(each, method))
          return Modifier.isStatic(each.getModifiers()) || Modifier.isPrivate(each.getModifiers());
    } catch (ClassNotFoundException | LinkageError missing) {
      return false;
    }
    return false;
  }

  /** The declared types of what the lambda captured, if they can be told. */
  List<Class<?>> captured(HeapNode.Lambda lambda, Restore restore) {
    List<MethodRef> found = code.get(header(lambda));
    if (found == null) return List.of();
    MethodRef method = found.get(0);
    try {
      List<Class<?>> types =
          MethodType.fromMethodDescriptorString(method.descriptor(), restore.loader())
              .parameterList();
      // A receiver comes first, if there is one.
      return types.size() < lambda.captured().size()
              || !passesToApplication(lambda, restore)
              || !isStatic(restore.type(method.className()), method)
          ? List.of()
          : types.subList(0, lambda.captured().size());
    } catch (TypeNotPresentException | ClassNotFoundException missing) {
      return List.of();
    }
  }

  private static boolean isStatic(Class<?> owner, MethodRef method) {
    return Arrays.stream(owner.getDeclaredMethods())
        .anyMatch(m -> isMethod(m, method) && Modifier.isStatic(m.getModifiers()));
  }

  private static boolean isMethod(Method found, MethodRef method) {
    return found.getName().equals(method.name())
        && type(found).toMethodDescriptorString().equals(method.descriptor());
  }

  /** Numbers a place that makes lambdas while its class is being loaded. */
  synchronized int number(Site site) {
    sites.add(site);
    return sites.size() - 1;
  }

  /** What a place in the code yields for the lambda that it has just made. */
  synchronized Object made(Object lambda, int number, Gaps gaps) {
    Site site = sites.get(number);
    madeBy.putIfAbsent(lambda.getClass(), site);
    if (site.captures) return lambda;
    Gap gap = unclear.get(site);
    if (gap != null)
      throw gaps.touch(gap, "Several places in the code could have made the lambda at");
    Object first = single.putIfAbsent(site, lambda);
    return first == null ? lambda : first;
  }

  /** JDK code has just returned this object. Nobody knows which of its lambdas are the same. */
  synchronized void returned(Object object, Gaps gaps) {
    if (ofJdk.isEmpty() || !object.getClass().isHidden() || restored.containsKey(object)) return;
    String name = object.getClass().getName();
    int mark = name.indexOf("$$Lambda");
    Gap gap = mark < 0 ? null : ofJdk.get(name.substring(0, mark));
    if (gap != null && object.getClass().getDeclaredFields().length == 0)
      throw gaps.touch(gap, "The JDK may just have returned the lambda at");
  }

  /** The recorded lambda behind an object, if it is one made again. */
  synchronized Gaps.@Nullable Known restored(Object object) {
    return restored.get(object);
  }

  synchronized void restored(Object object, Gaps.Known known) {
    restored.put(object, known);
  }

  /** What the recorder would write about a lambda of the replayed code, without its captures. */
  synchronized HeapNode.@Nullable Lambda describe(Object object) {
    Site site = madeBy.get(object.getClass());
    if (site == null) return null;
    // In another version, the name may have belonged to other code.
    List<MethodRef> recorded = programs.recorded(site.implementation);
    if (recorded.size() != 1) return null;
    return new HeapNode.Lambda(
        site.createdIn,
        Arrays.stream(object.getClass().getInterfaces()).map(Class::getName).toList(),
        recorded.get(0),
        List.of());
  }

  /**
   * Makes a recorded lambda again.
   *
   * @param alike how many lambdas in the same graph have the same description and no captures
   */
  Object make(
      HeapNode.Lambda lambda,
      List<@Nullable Object> captured,
      int alike,
      Restore restore,
      Gaps gaps,
      Gap gap)
      throws ReflectiveOperationException {
    List<MethodRef> found = Objects.requireNonNull(code.get(header(lambda)));
    // Loading the class finds the places in it.
    Class<?> creator = restore.type(lambda.createdIn());
    synchronized (this) {
      if (captured.isEmpty()) {
        List<Site> places =
            sites.stream()
                .filter(
                    site ->
                        !site.captures
                            && site.createdIn.equals(lambda.createdIn())
                            && site.functional.equals(lambda.interfaces().get(0))
                            && found.contains(site.implementation))
                .toList();
        if (places.size() == 1 && alike == 1) {
          Object made = single.get(places.get(0));
          if (made == null) {
            made = make(creator, lambda, found.get(0), captured, restore);
            single.put(places.get(0), made);
          }
          return made;
        }
        for (Site place : places) {
          unclear.put(place, gap);
          if (single.containsKey(place))
            throw gaps.touch(gap, "Several places in the code could have made the lambda at");
        }
        if (Catalogue.isPlatform(creator)) ofJdk.put(lambda.createdIn(), gap);
      }
      return make(creator, lambda, found.get(0), captured, restore);
    }
  }

  private static Object make(
      Class<?> creator,
      HeapNode.Lambda lambda,
      MethodRef method,
      List<@Nullable Object> captured,
      Restore restore)
      throws ReflectiveOperationException {
    MethodHandles.Lookup lookup = lookup(creator);
    List<Class<?>> interfaces = new ArrayList<>();
    for (String name : lambda.interfaces()) interfaces.add(restore.type(name));
    Class<?> functional = interfaces.remove(0);
    List<Method> open =
        Arrays.stream(functional.getMethods())
            .filter(m -> Modifier.isAbstract(m.getModifiers()) && !isOfObject(m))
            .toList();
    if (open.isEmpty()) throw new IllegalArgumentException("Not functional: " + functional);
    MethodType called = type(open.get(0));
    MethodHandle target = target(lookup, method, restore);
    int count = captured.size();
    MethodType exact = exact(target.type().dropParameterTypes(0, count), called);
    boolean isPortable =
        Serializable.class.isAssignableFrom(functional) || interfaces.contains(Serializable.class);
    List<Object> arguments = new ArrayList<>(List.of(called, target, exact));
    arguments.add(
        LambdaMetafactory.FLAG_MARKERS
            | LambdaMetafactory.FLAG_BRIDGES
            | (isPortable ? LambdaMetafactory.FLAG_SERIALIZABLE : 0));
    arguments.add(interfaces.size());
    arguments.addAll(interfaces);
    List<MethodType> bridges =
        open.stream().map(Lambdas::type).distinct().filter(t -> !t.equals(called)).toList();
    arguments.add(bridges.size());
    arguments.addAll(bridges);
    try {
      return LambdaMetafactory.altMetafactory(
              lookup,
              open.get(0).getName(),
              MethodType.methodType(functional, target.type().parameterList().subList(0, count)),
              arguments.toArray())
          .getTarget()
          .invokeWithArguments(captured);
    } catch (Throwable failure) {
      throw new IllegalArgumentException("Cannot make " + lambda.implementation(), failure);
    }
  }

  /** What the lambda gets and gives, as declared by the method but boxed as the interface wants. */
  private static MethodType exact(MethodType taken, MethodType called) {
    MethodType exact = taken;
    for (int i = 0; i < taken.parameterCount(); i++)
      exact = exact.changeParameterType(i, exact(taken.parameterType(i), called.parameterType(i)));
    return exact.changeReturnType(exact(taken.returnType(), called.returnType()));
  }

  private static Class<?> exact(Class<?> taken, Class<?> called) {
    return called.isPrimitive() ? called : MethodType.methodType(taken).wrap().returnType();
  }

  /** Every object has these, so an interface that declares them again leaves nothing open. */
  private static boolean isOfObject(Method method) {
    for (Method each : Object.class.getMethods())
      if (each.getName().equals(method.getName())
          && Arrays.equals(each.getParameterTypes(), method.getParameterTypes())) return true;
    return false;
  }

  /**
   * All rights of the class, which the metafactory insists on. Only the JDK's own lookup has them.
   */
  private static MethodHandles.Lookup lookup(Class<?> creator) throws ReflectiveOperationException {
    Field all = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
    all.setAccessible(true);
    return ((MethodHandles.Lookup) all.get(null)).in(creator);
  }

  static MethodType type(Method method) {
    return MethodType.methodType(method.getReturnType(), method.getParameterTypes());
  }

  private static MethodHandle target(MethodHandles.Lookup lookup, MethodRef method, Restore restore)
      throws ReflectiveOperationException {
    Class<?> owner = restore.type(method.className());
    MethodType type = MethodType.fromMethodDescriptorString(method.descriptor(), restore.loader());
    if (method.isConstructor()) return lookup.findConstructor(owner, type);
    // The record does not say static or not; no class has both with one descriptor.
    try {
      return lookup.findStatic(owner, method.name(), type);
    } catch (NoSuchMethodException | IllegalAccessException notStatic) {
      return lookup.findVirtual(owner, method.name(), type);
    }
  }
}
