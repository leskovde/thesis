package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.ExtraStatic;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.lang.instrument.ClassFileTransformer;
import java.lang.ref.WeakReference;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.CRC32C;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import org.jspecify.annotations.Nullable;

/**
 * Computes the instrumented form of a class from its original bytecode. The JVM calls it for every
 * class that is loaded or retransformed; it always starts from the original, so removing a probe is
 * the same operation as installing one.
 */
final class Weaver implements ClassFileTransformer {
  /** What the session wants to hear about. */
  interface Listener {
    /**
     * A probe now has instrumented code. For a class being loaded this is called just before the
     * class can run; for a loaded class, before the JVM has accepted the new code.
     */
    void woven(Probe probe, boolean isLoading);

    void failed(MethodRef method, String reason);
  }

  private static final String OWN = "cz.cuni.mff.d3s.autodebugger.agent.boot.";
  private static final Set<String> CALLERS_OF_NATIVES = Set.copyOf(JdkBoundary.callersOfNatives());

  private final CallTracker tracker;
  private final Crossings crossings = new Crossings();
  private final int callsPerSecond;
  private final Listener listener;

  private final List<MethodPattern> patterns = new CopyOnWriteArrayList<>();
  private final List<ExtraStatic> statics = new CopyOnWriteArrayList<>();
  private final Map<MethodRef, Probe> probes = new ConcurrentHashMap<>();
  private final Map<MethodRef, Site.Crossing> crossingSites = new ConcurrentHashMap<>();

  /** Methods that must not be woven again, because an attempt failed. */
  private final Set<MethodRef> refused = ConcurrentHashMap.newKeySet();

  /** Classes that must be left alone entirely, for the same reason. */
  private final Set<String> refusedClasses = ConcurrentHashMap.newKeySet();

  /** Checksums of the original bytecode of every class that was changed, by class name. */
  private final Map<String, Set<Long>> originals = new ConcurrentHashMap<>();

  /** While restoring: classes seen again, with the checksum of what the JVM now runs. */
  private final Map<String, Set<Long>> restored = new ConcurrentHashMap<>();

  /** Application classes whose constructors run as part of a probed constructor. */
  private final Map<String, Site.SuperConstructor> superConstructors = new ConcurrentHashMap<>();

  private final List<WeakReference<ClassLoader>> servedLoaders = new CopyOnWriteArrayList<>();
  private final Set<String> watched = ConcurrentHashMap.newKeySet();

  /** For each pattern, the classes it was applied to, so that a class cannot slip through. */
  private final Map<MethodPattern, Set<String>> considered = new ConcurrentHashMap<>();

  private volatile boolean isRestoring;
  private volatile boolean sawNewClass;

  Weaver(CallTracker tracker, int callsPerSecond, Listener listener) {
    this.tracker = tracker;
    this.callsPerSecond = callsPerSecond;
    this.listener = listener;
  }

  Crossings crossings() {
    return crossings;
  }

  void addPattern(MethodPattern pattern) {
    patterns.add(pattern);
  }

  void removePattern(MethodPattern pattern) {
    patterns.remove(pattern);
  }

  /** Whether a loaded class has methods to probe, but was loaded unseen while that was asked. */
  boolean isMissed(Class<?> type) {
    String name = type.getName();
    for (MethodPattern pattern : patterns) {
      if (asks(pattern, type.getClassLoader(), name)
          && !considered.getOrDefault(pattern, Set.of()).contains(name)) {
        return true;
      }
    }
    return false;
  }

  void consider(Class<?> type) {
    for (MethodPattern pattern : patterns) {
      if (asks(pattern, type.getClassLoader(), type.getName())) {
        consider(pattern, type.getName());
      }
    }
  }

  private void consider(MethodPattern pattern, String name) {
    considered.computeIfAbsent(pattern, p -> ConcurrentHashMap.newKeySet()).add(name);
  }

  /** Adds fields to the state of matching calls, of present and future probes. */
  void addStatics(List<ExtraStatic> extra) {
    statics.addAll(extra);
    probes.values().forEach(probe -> probe.addStatics(statics));
  }

  List<MethodPattern> patterns() {
    return patterns;
  }

  Map<MethodRef, Probe> probes() {
    return probes;
  }

  /** Gives up on a method until the user asks for it again. */
  void refuse(MethodRef method) {
    refused.add(method);
    probes.remove(method);
  }

  /** Lets a method be tried again after the user asks for it anew. */
  void reconsider(MethodPattern pattern) {
    refused.removeIf(
        method ->
            pattern.matchesClass(method.className())
                && pattern.matchesMethod(method.name(), method.descriptor()));
  }

  void refuseClass(String name) {
    refusedClasses.add(name);
  }

  /** Superclasses that must be watched but whose loaded code is not known to be woven yet. */
  Set<String> unwatchedSuperclasses() {
    Set<String> names = new TreeSet<>(superConstructors.keySet());
    names.removeAll(watched);
    return names;
  }

  Set<String> changedClasses() {
    return originals.keySet();
  }

  void startRestoring() {
    isRestoring = true;
  }

  /** Why a class is not known to be restored, or null when its bytecode is the original. */
  @Nullable String restorationProblem(String name) {
    Set<Long> now = restored.get(name);
    if (now == null) {
      return "was not retransformed";
    }
    Set<Long> before = originals.getOrDefault(name, Set.of());
    return before.containsAll(now) ? null : "bytecode differs from the original";
  }

  @Override
  public byte @Nullable [] transform(
      @Nullable ClassLoader loader,
      @Nullable String internalName,
      @Nullable Class<?> claimed,
      @Nullable ProtectionDomain domain,
      byte[] bytes) {
    if (internalName == null || isOwn(loader)) {
      return null;
    }
    String name = internalName.replace('/', '.');
    if (name.startsWith(OWN)) {
      return null;
    }
    // When a class is loaded while another is being retransformed, HotSpot passes that other one.
    Class<?> redefined = claimed != null && claimed.getName().equals(name) ? claimed : null;
    if (redefined == null) {
      sawNewClass = true;
    }
    if (isRestoring) {
      restored.computeIfAbsent(name, n -> ConcurrentHashMap.newKeySet()).add(checksum(bytes));
      return null;
    }
    // The JVM swallows whatever is thrown here, so failures must be reported explicitly.
    return tracker.unobserved(
        () -> {
          try {
            return weave(loader, name, redefined, bytes);
          } catch (Throwable failure) {
            reportFailure(name, failure);
            return null;
          }
        });
  }

  /** Compared by name, because an earlier session's loader may come from another class path. */
  static boolean isOwn(@Nullable ClassLoader loader) {
    return loader != null && loader.getClass().getName().equals(OWN + "IsolatedLoader");
  }

  /**
   * Whether a pattern may select methods of a class. The recorder itself runs on {@code java.lang}
   * and a few other classes even while it checks whether to record, so those are out of bounds; and
   * a pattern that starts with a wildcard is about the application, not the JDK.
   */
  static boolean asks(MethodPattern pattern, @Nullable ClassLoader loader, String name) {
    boolean isJdk = loader == null || loader == ClassLoader.getPlatformClassLoader();
    return pattern.matchesClass(name)
        && !isUntouchable(name)
        && !(isJdk && pattern.className().startsWith("*"));
  }

  static boolean isUntouchable(String name) {
    return name.startsWith("java.lang.")
        || name.startsWith("jdk.internal.")
        || name.startsWith("java.util.concurrent.atomic.")
        || name.startsWith("java.util.concurrent.locks.")
        || name.startsWith("java.util.concurrent.ConcurrentHashMap")
        || name.startsWith(OWN);
  }

  /** True once after any class has been loaded since the last question. */
  boolean takeSawNewClass() {
    boolean saw = sawNewClass;
    sawNewClass = false;
    return saw;
  }

  private void reportFailure(String name, Throwable failure) {
    String reason = "cannot be instrumented: " + failure;
    boolean isProbed = false;
    for (MethodPattern pattern : patterns) {
      if (pattern.matchesClass(name)) {
        isProbed = true;
        MethodRef asked = pattern.asMethod();
        listener.failed(new MethodRef(name, asked.name(), asked.descriptor()), reason);
      }
    }
    if (!isProbed) {
      listener.failed(anyMethod(name), "crossings made here are not recorded: " + failure);
    }
  }

  static MethodRef anyMethod(String className) {
    return new MethodRef(className, "*", "(*)");
  }

  private byte @Nullable [] weave(
      @Nullable ClassLoader loader, String name, @Nullable Class<?> redefined, byte[] bytes) {
    if (refusedClasses.contains(name)) {
      return null;
    }
    List<MethodPattern> asked = new ArrayList<>();
    for (MethodPattern pattern : patterns) {
      if (asks(pattern, loader, name)) {
        asked.add(pattern);
        consider(pattern, name);
      }
    }
    boolean isApplication =
        loader != null && loader != ClassLoader.getPlatformClassLoader() && !isJdkTool(name);
    ClassReader reader = new ClassReader(bytes);
    boolean hasNatives =
        (isApplication || CALLERS_OF_NATIVES.contains(name)) && NativeCalls.areIn(reader);
    boolean mayCross = crossings.mayConcern(name, redefined, reader);
    Site.SuperConstructor asSuper = superConstructors.get(name);
    if (asked.isEmpty() && !hasNatives && !mayCross && asSuper == null) {
      return null;
    }
    if (!isServed(loader)) {
      for (MethodPattern pattern : asked) {
        listener.failed(
            pattern.isExact() ? pattern.asMethod() : anyMethod(name),
            "its class loader hides the recorder's bridge class");
      }
      if (asked.isEmpty()) {
        listener.failed(
            anyMethod(name), "crossings made here are not recorded: class loader hides the bridge");
      }
      return null;
    }
    ClassOutline outline = ClassOutline.of(reader);
    Map<String, Integer> sites = new HashMap<>();
    List<Probe> woven = new ArrayList<>();
    if (mayCross) {
      chooseCrossings(name, redefined, outline, sites);
    }
    // A probe on a boundary method wins: the user asked for that method as a call of its own.
    chooseProbes(name, asked, outline, sites, woven);
    boolean isConstructorProbed = woven.stream().anyMatch(probe -> probe.method().isConstructor());
    if (asSuper != null || isConstructorProbed) {
      watchConstructors(name, reader.getSuperName(), outline, sites);
    }
    if (sites.isEmpty() && !hasNatives) {
      return null;
    }
    ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
    reader.accept(rewriter(writer, outline, sites, hasNatives), ClassReader.EXPAND_FRAMES);
    byte[] result = writer.toByteArray();
    originals.computeIfAbsent(name, n -> ConcurrentHashMap.newKeySet()).add(checksum(bytes));
    for (Probe probe : woven) {
      listener.woven(probe, redefined == null);
    }
    return result;
  }

  private void chooseProbes(
      String name,
      List<MethodPattern> asked,
      ClassOutline outline,
      Map<String, Integer> sites,
      List<Probe> woven) {
    for (MethodPattern pattern : asked) {
      boolean isFound = false;
      for (ClassOutline.Method method : outline.methods()) {
        if (!pattern.matchesMethod(method.name, method.descriptor)
            || (!pattern.isExact() && method.is(Opcodes.ACC_SYNTHETIC | Opcodes.ACC_ABSTRACT))
            || method.name.equals("<clinit>")) {
          continue;
        }
        isFound = true;
        MethodRef ref = new MethodRef(name, method.name, method.descriptor);
        if (refused.contains(ref)) {
          continue;
        }
        String obstacle = obstacle(method);
        if (obstacle != null) {
          refused.add(ref);
          listener.failed(ref, obstacle);
          continue;
        }
        Probe probe =
            probes.computeIfAbsent(
                ref, r -> new Probe(r, outline.staticReads(method), callsPerSecond));
        // Once more after the probe became visible, for a request that was made meanwhile.
        probe.addStatics(statics);
        tracker.add(probe);
        sites.put(method.key(), probe.id());
        if (!woven.contains(probe)) {
          woven.add(probe);
        }
      }
      if (!isFound && pattern.isExact() && refused.add(pattern.asMethod())) {
        listener.failed(pattern.asMethod(), "the class declares no such method");
      }
    }
  }

  /**
   * Wraps the constructors that a probed constructor of this class may run on the same object, and
   * asks for the same in the superclass. JDK classes are left alone: every collection and exception
   * would pay for it, so there an exception from {@code super(...)} is declared as a loss instead.
   */
  private void watchConstructors(
      String name, @Nullable String superName, ClassOutline outline, Map<String, Integer> sites) {
    Site.SuperConstructor site = superSite(name);
    watched.add(name);
    for (ClassOutline.Method method : outline.methods()) {
      if (method.isConstructor() && obstacle(method) == null) {
        sites.putIfAbsent(method.key(), site.id());
      }
    }
    if (superName != null && !ClassOutline.isJdk(superName)) {
      superSite(superName.replace('/', '.'));
    }
  }

  private Site.SuperConstructor superSite(String className) {
    Site.SuperConstructor site =
        superConstructors.computeIfAbsent(
            className, n -> new Site.SuperConstructor(Bridge.newSite(), n));
    tracker.add(site);
    return site;
  }

  private static @Nullable String obstacle(ClassOutline.Method method) {
    if (method.is(Opcodes.ACC_NATIVE)) {
      return "native methods have no bytecode";
    }
    if (method.is(Opcodes.ACC_ABSTRACT)) {
      return "abstract methods have no bytecode";
    }
    if (method.isConstructor() && method.initialisations != 1) {
      return "unusual constructor with " + method.initialisations + " calls to super() or this()";
    }
    return null;
  }

  private void chooseCrossings(
      String name, @Nullable Class<?> redefined, ClassOutline outline, Map<String, Integer> sites) {
    for (ClassOutline.Method method : outline.methods()) {
      if (method.is(Opcodes.ACC_ABSTRACT)
          || !crossings.concerns(name, redefined, outline, method)) {
        continue;
      }
      MethodRef ref = new MethodRef(name, method.name, method.descriptor);
      String obstacle = obstacle(method);
      if (obstacle != null) {
        if (refused.add(ref)) {
          listener.failed(ref, "crossings are not recorded: " + obstacle);
        }
        continue;
      }
      Site.Crossing site = crossingSites.computeIfAbsent(ref, Site.Crossing::of);
      tracker.add(site);
      sites.put(method.key(), site.id());
    }
  }

  private static ClassVisitor rewriter(
      ClassWriter writer, ClassOutline outline, Map<String, Integer> sites, boolean natives) {
    return new ClassVisitor(Opcodes.ASM9, writer) {
      private String owner = "";

      @Override
      public void visit(
          int version,
          int access,
          String name,
          @Nullable String signature,
          @Nullable String superName,
          String @Nullable [] interfaces) {
        owner = name;
        super.visit(version, access, name, signature, superName, interfaces);
      }

      @Override
      public @Nullable MethodVisitor visitMethod(
          int access,
          String name,
          String descriptor,
          @Nullable String signature,
          String @Nullable [] exceptions) {
        MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
        ClassOutline.Method method = outline.method(name, descriptor);
        int site = sites.getOrDefault(name + descriptor, 0);
        return method == null || (site == 0 && !natives)
            ? next
            : new MethodRewriter(next, owner, outline, method, site, natives);
      }
    };
  }

  /** Whether code of this loader can call the bridge; asking may run the loader's own code. */
  private boolean isServed(@Nullable ClassLoader loader) {
    if (loader == null) {
      return true;
    }
    for (WeakReference<ClassLoader> served : servedLoaders) {
      if (served.get() == loader) {
        return true;
      }
    }
    try {
      if (Class.forName(Bridge.class.getName(), false, loader) != Bridge.class) {
        return false;
      }
    } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
      return false;
    }
    servedLoaders.add(new WeakReference<>(loader));
    return true;
  }

  private static boolean isJdkTool(String name) {
    return name.startsWith("jdk.") || name.startsWith("sun.") || name.startsWith("com.sun.");
  }

  private static long checksum(byte[] bytes) {
    CRC32C crc = new CRC32C();
    crc.update(bytes);
    return ((long) bytes.length << 32) | crc.getValue();
  }
}
