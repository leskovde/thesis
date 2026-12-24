package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Claims in words. A reader relies on this text, so it is part of what must be trusted. */
final class Description {
  private Description() {}

  /** On one line: names and texts come from the file and could imitate lines of the report. */
  static String of(Claim claim) {
    return words(claim).replaceAll("[\\p{Cc}\\p{Cf}\\u2028\\u2029]", "?");
  }

  private static String words(Claim claim) {
    if (claim instanceof Claim.Reproduces c)
      return "call " + c.call() + " reproduces in version " + c.version();
    if (claim instanceof Claim.Flips c)
      return "in version " + c.version() + ", " + of(c.change()) + " turns a miss into a hit";
    if (claim instanceof Claim.FlipsMinimally c)
      return words(new Claim.Flips(c.version(), c.change()))
          + ", and no single edit can be left out";
    if (claim instanceof Claim.Reverses c)
      return words(new Claim.Flips(c.version(), c.change()))
          + ", and undoing it in call "
          + c.other()
          + " turns a hit into a miss";
    if (claim instanceof Claim.WithGaps c)
      return words(c.claim())
          + ", from states of which one had "
          + c.gaps()
          + (c.gaps() == 1 ? " gap" : " gaps")
          + " and none had more";
    if (claim instanceof Claim.LeavingOut c)
      return words(c.claim())
          + ", not counting the added fields "
          + c.fields().stream()
              .map(f -> f.declaringClass() + "." + f.name())
              .collect(Collectors.joining(", "))
          + ", which nobody compared, and the order of hash containers with such keys";
    if (claim instanceof Claim.Refutes c)
      return "in version "
          + c.version()
          + ", "
          + (c.change().edits().isEmpty()
              ? "call " + c.change().call() + " as it was recorded"
              : "a created input, which may be impossible in the real program, made by "
                  + of(c.change())
                  + ",")
          + (c.holds() ? " is a hit although" : " is a miss although")
          + " the condition "
          + c.condition().method()
          + " (class SHA-256 "
          + c.condition().sha256()
          + (c.holds() ? ") holds: it is too wide" : ") does not hold: it is too narrow");
    if (claim instanceof Claim.ChangesRebased c)
      return "version "
          + c.from()
          + " does not do on the calls "
          + c.calls()
          + " what was recorded, but the same in two replays. From these replays to version "
          + c.to()
          + ", exactly "
          + c.changed()
          + " behave differently";
    Claim.ChangesExactly c = (Claim.ChangesExactly) claim;
    return "from version "
        + c.from()
        + " to "
        + c.to()
        + ", of the calls "
        + c.calls()
        + " exactly "
        + c.changed()
        + " behave differently";
  }

  private static String of(Change change) {
    return change.edits().stream()
        .map(edit -> of(change.joint(), edit))
        .collect(Collectors.joining("; ", "changing call " + change.call() + " by [", "]"));
  }

  private static String of(Snapshot state, Edit edit) {
    if (edit instanceof Edit.Text text)
      return place(state, edit.owner()) + ": \"" + text.old() + "\" -> \"" + text.now() + "\"";
    Edit.Splice splice = (Edit.Splice) edit;
    List<Integer> place = new ArrayList<>(edit.owner());
    place.add(splice.at());
    return place(state, place) + ": " + values(splice.old()) + " -> " + values(splice.now());
  }

  private static String values(List<Value> values) {
    return values.stream().map(Description::of).collect(Collectors.joining(", ", "(", ")"));
  }

  private static String of(Value value) {
    if (value instanceof Value.Primitive number) return number.type() + " " + number.bits();
    return value instanceof Value.Ref ref ? "object " + ref.node() : "null";
  }

  /** Falls back to numbers where a path leads nowhere, as it may in a rejected claim. */
  private static String place(Snapshot state, List<Integer> path) {
    StringBuilder text = new StringBuilder();
    List<Value> slots = state.roots();
    HeapNode node = null;
    for (int i = 0; i < path.size(); i++) {
      int slot = path.get(i);
      boolean statics = i == 1 && path.get(0) == state.roots().size();
      if (i == 0)
        text.append(slot == 0 ? "receiver" : slot == slots.size() ? "" : "arg[" + (slot - 1) + "]");
      else if (statics && slot >= 0 && slot < slots.size())
        text.append(
            state.statics().get(slot).declaringClass() + "::" + state.statics().get(slot).name());
      else if (node instanceof HeapNode.Instance object && slot >= 0 && slot < slots.size())
        text.append("." + object.fields().get(slot).name());
      else text.append("[" + slot + "]");
      if (i == 0 && slot == slots.size()) {
        slots = state.statics().stream().map(Snapshot.StaticField::value).toList();
        continue;
      }
      boolean reference = slot >= 0 && slot < slots.size() && slots.get(slot) instanceof Value.Ref;
      node = reference ? state.nodes().get(((Value.Ref) slots.get(slot)).node()) : null;
      slots = node == null ? List.of() : Snapshot.references(node);
    }
    return text.toString();
  }
}
