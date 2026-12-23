package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * The gaps of one replay, and the calls that {@link GapReads} weaves into application code to
 * notice when one is read.
 *
 * <p>A gap has an identity and nothing else. The first read decides the replay, whatever the
 * application does with the error.
 */
public final class Gaps {
  /**
   * @param node what the recorder knew. Nobody can have changed it, so the state after shows it too
   * @param objects what the node's references mean
   * @param number of the node in its graph, which is the same in every replay of the record
   */
  record Known(HeapNode node, List<Object> objects, Gap gap, int number) {}

  // A worker runs one replay at a time.
  private static volatile @Nullable Gaps current;

  private volatile IdentityHashMap<Object, Known> unread = new IdentityHashMap<>();
  // Not gaps themselves, but JDK code that is given one of these can read a gap in it.
  private volatile IdentityHashMap<Object, Gap> holders = new IdentityHashMap<>();
  private volatile IdentityHashMap<Object, Resources.Resource> resources = new IdentityHashMap<>();
  private volatile @Nullable GapTouched first;
  private volatile @Nullable Gap touched;
  // Gaps only until somebody needs them: the record has these lambdas.
  private final Set<Gap> postponed = new HashSet<>();
  private final Map<Gap, String> reasons = new HashMap<>();
  final StaticReads statics;
  final Lambdas lambdas;

  Gaps(ClassLoader application, Lambdas lambdas) {
    this.lambdas = lambdas;
    statics = new StaticReads(application, this);
    current = this;
  }

  void add(IdentityHashMap<Object, Known> more, IdentityHashMap<Object, Gap> holding) {
    // Copy, because threads of the JDK's pools may be reading.
    IdentityHashMap<Object, Known> all = new IdentityHashMap<>(unread);
    all.putAll(more);
    unread = all;
    IdentityHashMap<Object, Gap> held = new IdentityHashMap<>(holders);
    held.putAll(holding);
    holders = held;
  }

  @Nullable Known known(Object object) {
    Resources.Resource resource = resources.get(object);
    if (resource != null) return resource.known();
    Known gap = unread.get(object);
    return gap == null ? lambdas.restored(object) : gap;
  }

  boolean isUnread(Object object) {
    return unread.containsKey(object);
  }

  /**
   * The replayed code has made this lambda, which captures nothing. It may be the same object as a
   * recorded one that nobody has made again.
   */
  void notUnread(HeapNode.Lambda lambda) {
    for (Known known : unread.values())
      if (lambda.equals(known.node))
        throw touch(known.gap, "The replayed code may have made the same lambda as the one at");
  }

  /** This gap is a recorded lambda, and another replay can make it. */
  synchronized void postpone(Gap gap) {
    postponed.add(gap);
  }

  /** Whether the replay ended only because it did not make the recorded lambdas. */
  synchronized boolean needsLambdas() {
    return touched != null && postponed.contains(touched);
  }

  synchronized void explain(Gap gap, String reason) {
    reasons.put(gap, reason);
  }

  void add(Object standIn, Resources.Resource resource) {
    IdentityHashMap<Object, Resources.Resource> all = new IdentityHashMap<>(resources);
    all.put(standIn, resource);
    resources = all;
  }

  Resources.@Nullable Resource resource(@Nullable Object object) {
    return resources.get(object);
  }

  synchronized GapTouched touch(Gap gap, String reason) {
    GapTouched failure = first;
    if (failure == null) {
      String why = reasons.get(gap);
      failure = new GapTouched(reason + " " + gap.path() + (why == null ? "" : ": " + why));
      first = failure;
      touched = gap;
    }
    return failure;
  }

  Optional<Gap> touched() {
    return Optional.ofNullable(touched);
  }

  String reason() {
    GapTouched failure = first;
    return failure == null ? "" : String.valueOf(failure.getMessage());
  }

  void verify() {
    GapTouched failure = first;
    if (failure != null) throw failure;
  }

  /** Application code has just got hold of this reference. */
  public static void loaded(@Nullable Object value) {
    Gaps gaps = current;
    if (value == null || gaps == null) return;
    gaps.lambdas.returned(value, gaps);
    if (gaps.unread.isEmpty()) return;
    Known known = gaps.unread.get(value);
    if (known != null) throw gaps.touch(known.gap, "Read a gap in the recording:");
  }

  /** Application code has just made a lambda. Returns the one to go on with. */
  public static Object madeLambda(Object lambda, int site) {
    Gaps gaps = current;
    return gaps == null ? lambda : gaps.lambdas.made(lambda, site, gaps);
  }

  /** Application code is about to give this reference to JDK code. */
  public static void passed(@Nullable Object value) {
    if (value instanceof Object[]) compared(value);
  }

  /**
   * The same for JDK code whose answer is not in the record. It may ask a resource for more than
   * its methods tell.
   */
  public static void given(@Nullable Object value) {
    passed(value);
    Gaps gaps = current;
    if (value == null || gaps == null || gaps.resources.isEmpty()) return;
    used(value);
    if (value instanceof Object[] array) for (Object element : array) used(element);
  }

  /** Something other than calling its methods is about to happen to this object. */
  public static void used(@Nullable Object value) {
    Gaps gaps = current;
    if (gaps == null || gaps.resources.isEmpty()) return;
    Resources.Resource resource = gaps.resources.get(value);
    if (resource != null) throw gaps.touch(resource.known().gap(), "Looked at an unsaved object:");
  }

  /** Application code is about to test or cast this object. Only interfaces are as recorded. */
  public static void typed(@Nullable Object value, String type) {
    Gaps gaps = current;
    if (value == null || gaps == null || gaps.resources.isEmpty()) return;
    Resources.Resource resource = gaps.resources.get(value);
    if (resource == null) return;
    try {
      Class<?> asked = Class.forName(type, false, resource.type().getClassLoader());
      if (asked.isInstance(value) == asked.isAssignableFrom(resource.type())) return;
    } catch (ClassNotFoundException unknown) {
      // Then nobody knows the answer.
    }
    throw gaps.touch(resource.known().gap(), "Asked for the class of an unsaved object:");
  }

  /** JDK code is about to read this object's fields or nested elements by itself. */
  public static void searched(@Nullable Object value) {
    Gaps gaps = current;
    if (value == null || gaps == null) return;
    IdentityHashMap<Object, Known> all = new IdentityHashMap<>(gaps.unread);
    gaps.resources.forEach((object, resource) -> all.put(object, resource.known()));
    if (all.isEmpty()) return;
    Gap gap = Reach.firstGap(value, all);
    if (gap != null) throw gaps.touch(gap, "Gave JDK code a gap in the recording:");
  }

  /**
   * JDK code gets a method of the JDK that reads arrays, such as {@code Arrays::stream}. Nobody
   * sees which arrays it is called with.
   */
  public static void handedReader() {
    Gaps gaps = current;
    if (gaps == null) return;
    for (var holder : gaps.holders.entrySet())
      if (holder.getKey() instanceof Object[])
        throw gaps.touch(holder.getValue(), "JDK code may read a gap in the recording:");
  }

  /** Generated code is about to read every component of this record. */
  public static void compared(@Nullable Object value) {
    Gaps gaps = current;
    if (value == null || gaps == null || gaps.holders.isEmpty()) return;
    Gap gap = gaps.holders.get(value);
    if (gap != null) throw gaps.touch(gap, "Gave JDK code a gap in the recording:");
  }

  /** Application code has just read a static field, known by its number. */
  public static void readStatic(int site) {
    Gaps gaps = current;
    if (gaps != null) gaps.statics.read(site);
  }

  public static void wroteStatic(int site) {
    Gaps gaps = current;
    if (gaps != null) gaps.statics.wrote(site);
  }

  /** Application code is about to read a field by reflection. */
  public static void reflected(java.lang.reflect.Field field) {
    Gaps gaps = current;
    if (gaps != null) gaps.statics.reflected(field);
  }

  /** Stands in for {@link java.lang.invoke.MethodHandles.Lookup#findStaticVarHandle}. */
  public static java.lang.invoke.VarHandle findStaticVarHandle(
      java.lang.invoke.MethodHandles.Lookup lookup, Class<?> owner, String name, Class<?> type)
      throws ReflectiveOperationException {
    var handle = lookup.findStaticVarHandle(owner, name, type);
    Gaps gaps = current;
    if (gaps != null) gaps.statics.named(owner, name, type);
    return handle;
  }

  public static void enteredInitializer() {
    Gaps gaps = current;
    if (gaps != null) gaps.statics.initializers.incrementAndGet();
  }

  public static void leftInitializer() {
    Gaps gaps = current;
    if (gaps != null) gaps.statics.initializers.decrementAndGet();
  }
}
