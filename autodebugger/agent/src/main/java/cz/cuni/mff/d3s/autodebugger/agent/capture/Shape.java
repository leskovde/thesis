package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** What the recorder needs to know about a class to copy its instances. Computed once per class. */
final class Shape {
  enum Kind {
    TEXT,
    CLASS,
    ENUM,
    PRIMITIVE_ARRAY,
    REFERENCE_ARRAY,
    HASHED,
    INSTANCE,
    OPAQUE
  }

  static final String HANDLE = "stands for a resource outside the heap";

  /** JVM machinery whose state means nothing in another process. */
  private static final Set<String> MACHINERY =
      Set.of(
          "java.lang.ClassLoader",
          "java.lang.Module",
          "java.lang.ModuleLayer",
          "java.lang.StackWalker",
          "java.lang.Thread",
          "java.lang.ThreadGroup",
          "java.lang.ThreadLocal",
          "java.lang.invoke.CallSite",
          "java.lang.invoke.MethodHandle",
          "java.lang.invoke.MethodHandles$Lookup",
          "java.lang.invoke.MethodType",
          "java.lang.invoke.VarHandle",
          "java.lang.ref.Cleaner",
          "java.lang.ref.Reference",
          "java.lang.ref.ReferenceQueue",
          "java.lang.reflect.AccessibleObject",
          "java.lang.reflect.Proxy",
          "java.security.Provider",
          "java.util.zip.Deflater",
          "java.util.zip.Inflater",
          "jdk.internal.reflect.ConstantPool");

  private static final Set<String> HANDLES = Set.copyOf(JdkBoundary.handles());

  private static final Set<String> LOGGERS =
      Set.of(
          "java.lang.System$Logger",
          "java.util.logging.Logger",
          "org.apache.commons.logging.Log",
          "org.apache.logging.log4j.Logger",
          "org.apache.log4j.Logger",
          "org.slf4j.Logger");

  /** JDK containers laid out by hash code, which differs between JVMs for many keys. */
  static final Set<String> HASHED =
      Set.of(
          "java.util.HashMap",
          "java.util.HashSet",
          "java.util.Hashtable",
          "java.util.IdentityHashMap",
          "java.util.ImmutableCollections$MapN",
          "java.util.ImmutableCollections$SetN",
          "java.util.LinkedHashMap",
          "java.util.LinkedHashSet",
          "java.util.concurrent.ConcurrentHashMap");

  final String name;
  final Kind kind;

  /** Why instances cannot be saved, for {@link Kind#OPAQUE}. */
  final String reason;

  final Loss.Kind lossKind;

  /** Something about every instance that the snapshot does not show, or null. */
  final @Nullable String caveat;

  final Slot[] fields;

  /** All static fields of the class and its supertypes, except compiler-made ones. */
  final Slot[] statics;

  /**
   * Final static fields that hold objects: those among {@link #statics} and those of enclosing
   * classes, because a constant is often an instance of a class nested in its holder.
   */
  final Slot[] constants;

  final boolean isPlatform;

  /** Whether a static-final field names the object completely, so its contents are not needed. */
  final boolean isNamedByConstant;

  private Shape(Class<?> type, Kind kind, String reason, Loss.Kind lossKind) {
    this.name = type.getName();
    this.kind = kind;
    this.reason = reason;
    this.lossKind = lossKind;
    this.isPlatform = isPlatform(type);
    this.fields = new Slot[0];
    this.statics = new Slot[0];
    this.constants = new Slot[0];
    this.caveat = null;
    this.isNamedByConstant = false;
  }

  private Shape(Class<?> type, Set<String> names) {
    this.name = type.getName();
    this.isPlatform = isPlatform(type);
    List<Slot> instance = new ArrayList<>();
    List<Slot> fixed = new ArrayList<>();
    List<Slot> all = new ArrayList<>();
    for (Class<?> owner : withSupertypes(type)) {
      for (Field field : owner.getDeclaredFields()) {
        int modifiers = field.getModifiers();
        if (!Modifier.isStatic(modifiers)) {
          if (isEssential(owner.getName(), field.getName())) {
            instance.add(Memory.slot(field));
          }
        } else if (!field.isSynthetic()) {
          Slot slot = Memory.slot(field);
          all.add(slot);
          if (Modifier.isFinal(modifiers) && slot.isReference()) {
            fixed.add(slot);
          }
        }
      }
    }
    for (Class<?> outer : enclosing(type)) {
      for (Field field : outer.getDeclaredFields()) {
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers)
            && Modifier.isFinal(modifiers)
            && !field.isSynthetic()
            && !field.getType().isPrimitive()) {
          fixed.add(Memory.slot(field));
        }
      }
    }
    this.fields = instance.toArray(new Slot[0]);
    this.statics = all.toArray(new Slot[0]);
    this.constants = fixed.toArray(new Slot[0]);
    String opaque = opaqueReason(type, names);
    this.kind = opaque == null ? kindOf(type) : Kind.OPAQUE;
    this.reason = opaque == null ? "" : opaque;
    this.lossKind = Loss.Kind.UNSUPPORTED_OBJECT;
    this.caveat = kind == Kind.OPAQUE ? null : caveat(type, names);
    this.isNamedByConstant = instance.isEmpty() || !Collections.disjoint(names, LOGGERS);
  }

  static Shape of(Class<?> type) {
    if (type == String.class) {
      return new Shape(type, Kind.TEXT, "", Loss.Kind.UNSUPPORTED_OBJECT);
    }
    if (type == Class.class) {
      return new Shape(type, Kind.CLASS, "", Loss.Kind.UNSUPPORTED_OBJECT);
    }
    if (type.isArray()) {
      Kind kind =
          type.getComponentType().isPrimitive() ? Kind.PRIMITIVE_ARRAY : Kind.REFERENCE_ARRAY;
      return new Shape(type, kind, "", Loss.Kind.UNSUPPORTED_OBJECT);
    }
    Set<String> names = new HashSet<>();
    withSupertypes(type).forEach(each -> names.add(each.getName()));
    try {
      return new Shape(type, names);
    } catch (LinkageError | RuntimeException e) {
      // Typically a field whose type is missing from the application's class path.
      return new Shape(
          type, Kind.OPAQUE, "fields cannot be listed: " + e, Loss.Kind.INACCESSIBLE_FIELD);
    }
  }

  static boolean isPlatform(Class<?> type) {
    ClassLoader loader = type.getClassLoader();
    return loader == null || loader == ClassLoader.getPlatformClassLoader();
  }

  private static Kind kindOf(Class<?> type) {
    if (Enum.class.isAssignableFrom(type)) {
      return Kind.ENUM;
    }
    return HASHED.contains(type.getName()) ? Kind.HASHED : Kind.INSTANCE;
  }

  private static @Nullable String opaqueReason(Class<?> type, Set<String> names) {
    if (!Collections.disjoint(names, HANDLES)) {
      return HANDLE;
    }
    if (!Collections.disjoint(names, MACHINERY)) {
      return "JVM machinery";
    }
    if (type.isHidden()) {
      return "lambda or other hidden class";
    }
    return type.getName().startsWith("java.nio.Direct") ? "memory outside the heap" : null;
  }

  private static @Nullable String caveat(Class<?> type, Set<String> names) {
    if (Enum.class.isAssignableFrom(type)) {
      for (Class<?> c = type; c != null && c != Enum.class; c = c.getSuperclass()) {
        for (Field field : c.getDeclaredFields()) {
          int modifiers = field.getModifiers();
          if (!Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers)) {
            return "mutable state of an enum constant";
          }
        }
      }
    } else if (!HASHED.contains(type.getName())
        && (names.contains("java.util.HashMap") || names.contains("java.util.HashSet"))) {
      return "a subclass of a hash container is saved with this JVM's bucket layout";
    }
    return null;
  }

  /** Fields left out because they are derived from others or describe the recorded JVM. */
  private static boolean isEssential(String owner, String field) {
    return switch (owner) {
      case "java.lang.Throwable" -> !Set.of("backtrace", "stackTrace", "depth").contains(field);
      case "java.util.regex.Pattern" -> Set.of("pattern", "flags").contains(field);
      default -> true;
    };
  }

  /** The class, then its superclasses, then every interface; already linked, so nothing loads. */
  private static Set<Class<?>> withSupertypes(Class<?> type) {
    Set<Class<?>> all = new LinkedHashSet<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      all.add(c);
    }
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      addInterfaces(c, all);
    }
    return all;
  }

  /** The classes around a nested class, found by name and without loading application classes. */
  private static List<Class<?>> enclosing(Class<?> type) {
    List<Class<?>> found = new ArrayList<>();
    if (type.isHidden()) {
      return found;
    }
    String name = type.getName();
    ClassLoader loader = type.getClassLoader();
    for (int at = name.lastIndexOf('$'); at > 0; at = name.lastIndexOf('$', at - 1)) {
      Class<?> outer = null;
      if (!isPlatform(type) && loader != null) {
        outer = Memory.loaded(loader, name.substring(0, at));
      } else {
        try {
          outer = Class.forName(name.substring(0, at), false, loader);
        } catch (ClassNotFoundException notNested) {
          // The dollar sign was part of the name.
        }
      }
      if (outer != null) {
        found.add(outer);
      }
    }
    return found;
  }

  private static void addInterfaces(Class<?> type, Set<Class<?>> all) {
    for (Class<?> each : type.getInterfaces()) {
      if (all.add(each)) {
        addInterfaces(each, all);
      }
    }
  }
}
