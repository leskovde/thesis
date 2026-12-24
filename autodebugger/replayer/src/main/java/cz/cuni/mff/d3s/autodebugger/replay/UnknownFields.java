package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Fields that the replayed version added to recorded objects. No recording has their values, so the
 * first read ends the replay, unless the program wrote the field before. Objects that the replayed
 * code makes are not listed here.
 *
 * <p>A hash container is worse: where the program would find a key depends on the hash, and that
 * may depend on such a field. Its keys are then in arbitrary buckets. The program can still look
 * for a key that is different from all of them whatever they hold in the new fields. Everything
 * else that depends on the hash ends the replay.
 */
final class UnknownFields {
  private record Mark(Set<AddedField> fields, Gap place) {}

  /** What the JDK does with one key, and nothing else that depends on the order. */
  private static final Set<String> KEYED =
      Set.of(
          "get",
          "getOrDefault",
          "containsKey",
          "contains",
          "put",
          "putIfAbsent",
          "add",
          "remove",
          "replace",
          "merge",
          "compute",
          "computeIfAbsent",
          "computeIfPresent");

  private record Table(List<Object> keys, Gap place) {}

  private final Programs programs;
  private final Gaps gaps;
  private final IdentityHashMap<Object, Mark> marks = new IdentityHashMap<>();
  private final IdentityHashMap<Object, Table> tables = new IdentityHashMap<>();
  // Nobody sees what is read through a VarHandle or a field updater.
  private final Set<AddedField> handles = new HashSet<>();
  private final Set<String> namesOfHandles = new HashSet<>();

  UnknownFields(Programs programs, Gaps gaps) {
    this.programs = programs;
    this.gaps = gaps;
  }

  /** Marks a rebuilt object. An initialiser of the new version gave final fields their values. */
  synchronized void mark(Object object, Gap place, boolean madeByInitializer) {
    Set<AddedField> unknown = new TreeSet<>();
    for (Class<?> c = object.getClass(); c != null; c = c.getSuperclass())
      for (Field field : added(c))
        if (!madeByInitializer || !Modifier.isFinal(field.getModifiers())) unknown.add(name(field));
    if (unknown.isEmpty()) return;
    marks.put(object, new Mark(unknown, place));
    for (AddedField field : unknown)
      if (handles.contains(field) || namesOfHandles.contains(field.name()))
        throw unseen(field, place);
  }

  List<Field> added(Class<?> type) {
    Set<String> names = programs.added(type.getName()).keySet();
    if (names.isEmpty() || !(type.getClassLoader() instanceof ApplicationLoader)) return List.of();
    return Arrays.stream(type.getDeclaredFields())
        .filter(f -> names.contains(f.getName()))
        .toList();
  }

  static AddedField name(Field field) {
    return new AddedField(field.getDeclaringClass().getName(), field.getName());
  }

  synchronized void read(@Nullable Object object, AddedField field) {
    Mark mark = marks.get(object);
    if (mark != null && mark.fields.contains(field)) throw read(field, mark.place);
  }

  private GapTouched read(AddedField field, Gap place) {
    return gaps.touch(place, "Read the new field " + field + ", not known for the object at");
  }

  private GapTouched unseen(AddedField field, Gap place) {
    return gaps.touch(
        place, "May read the new field " + field + " unseen, not known for the object at");
  }

  synchronized void wrote(@Nullable Object object, AddedField field) {
    Mark mark = marks.get(object);
    if (mark != null) mark.fields.remove(field);
  }

  /** The program read a field by reflection. */
  synchronized void reflected(Field field, @Nullable Object object) {
    if (!Modifier.isStatic(field.getModifiers())) read(object, name(field));
  }

  /** The program can now read this field in a way that nobody sees. */
  synchronized void handle(Field field) {
    if (programs.added(field.getDeclaringClass().getName()).containsKey(field.getName()))
      handled(name(field));
  }

  /** The same, if only the name is known. */
  synchronized void handle(String name) {
    for (var mark : marks.values())
      for (AddedField field : mark.fields)
        if (field.name().equals(name)) throw unseen(field, mark.place);
    namesOfHandles.add(name);
  }

  private void handled(AddedField field) {
    handles.add(field);
    for (var mark : marks.values())
      if (mark.fields.contains(field)) throw unseen(field, mark.place);
  }

  /** The JDK is about to copy all fields. */
  synchronized void copied(@Nullable Object object) {
    Mark mark = marks.get(object);
    if (mark != null && !mark.fields.isEmpty()) throw read(first(mark), mark.place);
  }

  private static AddedField first(Mark mark) {
    return mark.fields.iterator().next();
  }

  /** Generated code is about to read every component of this record. */
  synchronized void whole(@Nullable Object object) {
    copied(object);
    if (object == null || tables.isEmpty()) return;
    for (Field field : components(object.getClass())) handed(value(field, object));
  }

  /**
   * Generated code is about to compare two records. If a known component differs, so do the
   * records, whatever the others are.
   */
  synchronized void compared(@Nullable Object left, @Nullable Object right) {
    if (left == null || right == null || left == right || left.getClass() != right.getClass())
      return;
    Mark a = marks.get(left);
    Mark b = marks.get(right);
    if (a == null && b == null && tables.isEmpty()) return;
    GapNeeded needed = new GapNeeded();
    for (Field field : components(left.getClass())) {
      AddedField name = name(field);
      if (a != null && a.fields.contains(name)) needed.first(name, a.place);
      else if (b != null && b.fields.contains(name)) needed.first(name, b.place);
      else {
        Object x = value(field, left);
        Object y = value(field, right);
        if (x == y) continue;
        handed(x);
        handed(y);
        if (!Objects.equals(x, y)) return;
      }
    }
    if (needed.field != null && needed.place != null) throw read(needed.field, needed.place);
  }

  private static final class GapNeeded {
    @Nullable AddedField field;
    @Nullable Gap place;

    void first(AddedField field, Gap place) {
      if (this.field != null) return;
      this.field = field;
      this.place = place;
    }
  }

  private static List<Field> components(Class<?> record) {
    return Arrays.stream(record.getDeclaredFields())
        .filter(f -> !Modifier.isStatic(f.getModifiers()))
        .toList();
  }

  private static @Nullable Object value(Field field, Object object) {
    try {
      field.setAccessible(true);
      return field.get(object);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A container whose keys are in arbitrary buckets. */
  synchronized void table(Object container, List<Object> keys, Gap place) {
    tables.put(container, new Table(List.copyOf(keys), place));
  }

  synchronized boolean isTable(Object container) {
    return tables.containsKey(container);
  }

  /** The program calls a method of the JDK on this object. */
  synchronized void called(@Nullable Object receiver, @Nullable Object key, String method) {
    Table table = tables.get(receiver);
    if (table == null || receiver == null) return;
    if (method.equals("size") || method.equals("isEmpty") || method.equals("getClass")) return;
    if (method.equals("clear")) {
      tables.remove(receiver);
      return;
    }
    if (!KEYED.contains(method)) throw order(table);
    if (key == null) return;
    for (Object other : table.keys) {
      boolean[] same = {false};
      // Another try would find the same, and tell what it needed.
      if (gaps.fails(() -> same[0] = key.equals(other))) {
        repeat(key, other);
        throw order(table);
      }
      if (same[0]) throw order(table);
    }
  }

  private static void repeat(Object key, Object other) {
    try {
      boolean unused = key.equals(other);
    } catch (GapTouched needed) {
      throw needed;
    } catch (RuntimeException | Error own) {
      // The program would meet this too, but only if the hashes were equal.
    }
  }

  /** JDK code gets this object and may do anything with it. */
  synchronized void handed(@Nullable Object object) {
    Table table = tables.get(object);
    if (table != null) throw order(table);
  }

  private GapTouched order(Table table) {
    Object key = table.keys.get(0);
    Mark mark = marks.get(key);
    String why =
        mark == null || mark.fields.isEmpty()
            ? "new fields of its keys"
            : "the new field " + first(mark);
    return gaps.touch(
        table.place, "The hash depends on " + why + ", which is not known for the container at");
  }

  /** Everything that JDK code must not walk through. */
  synchronized void addTo(IdentityHashMap<Object, Gaps.Known> all) {
    marks.forEach(
        (object, mark) -> {
          if (!mark.fields.isEmpty()) all.put(object, unread(object, mark.place));
        });
    tables.forEach((object, table) -> all.put(object, unread(object, table.place)));
  }

  private static Gaps.Known unread(Object object, Gap place) {
    return new Gaps.Known(
        new HeapNode.Opaque(object.getClass().getName(), ""), List.of(), place, 0);
  }

  synchronized boolean areNone() {
    return marks.isEmpty() && tables.isEmpty();
  }
}
