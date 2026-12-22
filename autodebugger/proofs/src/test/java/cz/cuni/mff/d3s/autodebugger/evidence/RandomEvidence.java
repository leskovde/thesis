package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.evidence.Rules.Seen;
import cz.cuni.mff.d3s.autodebugger.proofs.RandomSnapshots;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Queue;
import java.util.Random;
import org.jspecify.annotations.Nullable;

/**
 * Random evidence around invented programs: every state gets a random but fixed behaviour. The
 * trials that the claim needs are all there, and most have the verdict that it needs. Then up to
 * three faults of all kinds are put in, which makes about half of the claims unfounded. The states
 * of the calls either all lack something that was not recorded, or none does.
 */
final class RandomEvidence {
  record Example(List<CallRecord> calls, List<Seen> trials, Claim claim, int faults) {}

  private static final MethodRef METHOD = new MethodRef("a.A", "run", "()I");

  private final Random random;
  private final boolean gaps;
  private final RandomSnapshots snapshots;
  private final Map<List<Object>, Seen> world = new HashMap<>();
  private final List<CallRecord> calls = new ArrayList<>();
  private final List<Seen> trials = new ArrayList<>();

  RandomEvidence(Random random, boolean gaps) {
    this.random = random;
    this.gaps = gaps;
    this.snapshots = new RandomSnapshots(random);
  }

  Example next() {
    world.clear();
    calls.clear();
    trials.clear();
    Claim claim =
        switch (random.nextInt(6)) {
          case 0 -> reproduces();
          case 1 -> flips(false);
          case 2, 3 -> flips(true);
          case 4 -> reverses();
          default -> changesExactly();
        };
    Collections.shuffle(trials, random);
    int faults = Math.max(0, random.nextInt(6) - 2);
    for (int i = 0; i < faults; i++) claim = spoil(claim);
    return new Example(List.copyOf(calls), List.copyOf(trials), claim, faults);
  }

  private Claim reproduces() {
    return new Claim.Reproduces(0, record(state(), Verdict.MISS));
  }

  private Claim flips(boolean minimal) {
    Change change = change();
    tryOut(change, Verdict.HIT);
    for (int i = 0; i < change.edits().size(); i++)
      if (minimal || random.nextBoolean()) tryOut(change.without(i), Verdict.MISS);
    return minimal ? new Claim.FlipsMinimally(0, change) : new Claim.Flips(0, change);
  }

  private Claim reverses() {
    for (int attempt = 0; attempt < 200; attempt++) {
      calls.clear();
      trials.clear();
      world.clear();
      Change change = change();
      if (change.edits().size() < 2) continue;
      State state = new State(change.joint());
      for (Edit edit : change.edits()) {
        if (!(edit instanceof Edit.Splice splice) || !number(splice.old()) || !number(splice.now()))
          continue;
        Change single = new Change(change.call(), change.joint(), List.of(edit));
        // The other call differs from this one by the edit and, mostly, the rest of the change.
        List<Edit> apart = random.nextInt(8) == 0 ? single.edits() : change.edits();
        long other = record(state.after(apart), Verdict.HIT);
        if (random.nextInt(4) == 0) retype(other);
        Snapshot before = CanonicalForm.of(call(other).before());
        Change back = new Change(other, before, List.of(edit.reversed()));
        if (!new State(before).fits(back.edits())) break;
        tryOut(single, Verdict.HIT);
        tryOut(back, Verdict.MISS);
        return new Claim.Reverses(0, single, other);
      }
    }
    throw new AssertionError("no change of a number can be made");
  }

  private Claim changesExactly() {
    List<Long> all = new ArrayList<>();
    List<Long> changed = new ArrayList<>();
    for (int i = random.nextInt(1, 4); i > 0; i--) {
      long id = record(state(), Verdict.MISS);
      all.add(id);
      Seen old = trials.get(trials.size() - 1);
      Seen now = random.nextBoolean() ? old : observe(1, id, old.state(), Verdict.HIT);
      if (!now.behaviour().equals(old.behaviour())) changed.add(id);
      trials.add(new Seen(1, id, old.state(), now.behaviour(), now.verdict(), true));
    }
    return new Claim.ChangesExactly(0, 1, all, changed);
  }

  /** Records a call, and a trial in which it reproduces. */
  private long record(Snapshot before, Verdict verdict) {
    long id = calls.size() + 1L;
    Seen seen = observe(0, id, CanonicalForm.of(before), verdict);
    calls.add(record(id, before, seen.behaviour().outcome(), seen.behaviour().after()));
    trials.add(seen);
    return id;
  }

  private static CallRecord record(long id, Snapshot before, Outcome outcome, Snapshot after) {
    return record(id, METHOD, before, outcome, after);
  }

  private static CallRecord record(
      long id, MethodRef method, Snapshot before, Outcome outcome, Snapshot after) {
    boolean lost = !before.isComplete() || !after.isComplete();
    return new CallRecord(
        id,
        OptionalLong.empty(),
        method,
        1,
        "main",
        0,
        0,
        new CallSite("a.A", "main", "A.java", 1),
        new Ambient("en", "UTC", Map.of()),
        before,
        List.of(),
        outcome,
        after,
        lost ? List.of(new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before", "a socket")) : List.of());
  }

  /** Another method, or another type of every object, so that the same path means other things. */
  private void retype(long id) {
    CallRecord call = call(id);
    boolean method = random.nextBoolean();
    Snapshot before = call.before();
    List<HeapNode> nodes = new ArrayList<>();
    for (HeapNode node : before.nodes())
      nodes.add(
          !method && node instanceof HeapNode.Instance object
              ? new HeapNode.Instance("a.Other", object.fields())
              : node);
    Snapshot retyped = new Snapshot(nodes, before.roots(), before.statics());
    calls.set(
        (int) id - 1,
        record(
            id,
            method ? new MethodRef("a.A", "other", "()I") : METHOD,
            retyped,
            call.outcome(),
            call.after()));
    trials.replaceAll(t -> t.call() == id ? seen(0, id, retyped, t.behaviour(), t.verdict()) : t);
  }

  private void tryOut(Change change, Verdict verdict) {
    trials.add(observe(0, change.call(), new State(change.joint()).after(change.edits()), verdict));
  }

  private Seen observe(int version, long call, Snapshot state, Verdict wanted) {
    return world.computeIfAbsent(
        List.of(version, call, state),
        fresh -> {
          Verdict verdict = random.nextInt(12) == 0 ? verdict() : wanted;
          return new Seen(version, call, state, behaviour(state), verdict, true);
        });
  }

  private Verdict verdict() {
    return Verdict.values()[random.nextInt(3)];
  }

  /** With gaps, the call mostly changes nothing, as a run cannot make more gaps. */
  private Behaviour behaviour(Snapshot before) {
    Snapshot result = new Snapshot(List.of(), List.of(primitive()));
    String type = random.nextInt(8) == 0 ? "a.Rare" : "a.Error";
    Outcome outcome =
        random.nextInt(5) == 0
            ? new Outcome.Threw(
                type,
                new Snapshot(
                    List.of(new HeapNode.Instance(type, List.of())), List.of(new Value.Ref(0))))
            : new Outcome.Returned(result);
    return Behaviour.of(outcome, gaps && random.nextInt(8) > 0 ? before : state());
  }

  private Snapshot state() {
    while (true) {
      Snapshot snapshot = CanonicalForm.of(snapshots.next());
      if (snapshot.isComplete() != gaps && !snapshot.roots().isEmpty()) return snapshot;
    }
  }

  /** One to four edits of one call, with a few objects brought in from elsewhere. */
  private Change change() {
    while (true) {
      Snapshot before = state();
      Snapshot joint = joint(before, state().nodes());
      List<Edit> edits = new ArrayList<>();
      Map<List<Integer>, HeapNode> places = places(before);
      List<List<Integer>> owners = new ArrayList<>(places.keySet());
      owners.add(List.of());
      owners.add(List.of(before.roots().size()));
      for (int i = random.nextInt(1, 5); i > 0; i--) {
        List<Integer> owner = owners.get(random.nextInt(owners.size()));
        Edit edit = edit(joint, owner, places.get(owner));
        List<Edit> more = new ArrayList<>(edits);
        more.add(random.nextInt(more.size() + 1), edit);
        State state = new State(joint);
        if (state.fits(more) && state.keepsShapes(more)) edits = more;
      }
      // An edit that changes nothing must not pass, though the state it leads to is right.
      if (random.nextInt(4) == 0)
        for (Map.Entry<List<Integer>, HeapNode> place : places.entrySet())
          if (place.getValue() instanceof HeapNode.Text text) {
            edits = new ArrayList<>(edits);
            edits.add(new Edit.Text(place.getKey(), text.value(), text.value()));
            break;
          }
      if (!edits.isEmpty()) return new Change(record(before, Verdict.MISS), joint, edits);
    }
  }

  private static Snapshot joint(Snapshot before, List<HeapNode> more) {
    int own = before.nodes().size();
    List<HeapNode> nodes = new ArrayList<>(before.nodes());
    for (HeapNode node : more.subList(0, Math.min(4, more.size()))) {
      // An array that refers back to the call's own objects and to other imported ones.
      List<Value> values = new ArrayList<>();
      for (Value value : Snapshot.references(node))
        values.add(
            value instanceof Value.Ref ref
                ? new Value.Ref(ref.node() % (own + Math.min(4, more.size())))
                : value);
      nodes.add(new HeapNode.Array("[a.A", values));
    }
    return new Snapshot(nodes, before.roots(), before.statics());
  }

  /** Every path without a cycle to an object, up to a bound. */
  private static Map<List<Integer>, HeapNode> places(Snapshot state) {
    Map<List<Integer>, HeapNode> places = new HashMap<>();
    Queue<List<Integer>> paths = new ArrayDeque<>(List.of(List.of()));
    while (!paths.isEmpty() && places.size() < 40) {
      List<Integer> path = paths.remove();
      List<Value> slots =
          path.isEmpty()
              ? state.roots()
              : Snapshot.references(Objects.requireNonNull(places.get(path)));
      for (int i = 0; i < slots.size(); i++) {
        if (slots.get(i) instanceof Value.Ref ref) {
          List<Integer> longer = new ArrayList<>(path);
          longer.add(i);
          places.put(longer, state.nodes().get(ref.node()));
          paths.add(longer);
        }
      }
    }
    return places;
  }

  private Edit edit(Snapshot joint, List<Integer> owner, @Nullable HeapNode node) {
    if (node instanceof HeapNode.Text text) return new Edit.Text(owner, text.value(), "other");
    List<Value> slots =
        node != null
            ? Snapshot.references(node)
            : owner.isEmpty()
                ? joint.roots()
                : joint.statics().stream().map(Snapshot.StaticField::value).toList();
    int width = node instanceof HeapNode.Hashed ? 2 : 1;
    boolean resizes = (node instanceof HeapNode.Hashed || node instanceof HeapNode.Array);
    int at = width * random.nextInt(slots.size() / width + 1);
    int removed = resizes && random.nextInt(3) == 0 ? 0 : Math.min(width, slots.size() - at);
    int added = resizes && random.nextInt(3) == 0 ? 0 : width;
    List<Value> old = slots.subList(at, at + removed);
    List<Value> now = new ArrayList<>();
    for (int i = 0; i < added; i++) now.add(like(joint, i < old.size() ? old.get(i) : null));
    return new Edit.Splice(owner, at, old, now);
  }

  private Value like(Snapshot joint, @Nullable Value old) {
    if (old instanceof Value.Primitive number)
      return new Value.Primitive(number.type(), random.nextInt(4));
    if (joint.nodes().isEmpty() || random.nextInt(4) == 0) return new Value.Null();
    return new Value.Ref(random.nextInt(joint.nodes().size()));
  }

  private Value primitive() {
    return new Value.Primitive(PrimitiveType.INT, random.nextInt(20));
  }

  private static boolean number(List<Value> values) {
    return values.size() == 1 && values.get(0) instanceof Value.Primitive;
  }

  private CallRecord call(long id) {
    return calls.get((int) id - 1);
  }

  private Claim spoil(Claim claim) {
    int at = trials.isEmpty() ? -1 : random.nextInt(trials.size());
    int kind = random.nextInt(at < 0 ? 4 : 10);
    if (kind == 0) return spoilRecord(claim);
    if (kind <= 3) return spoilClaim(claim);
    Seen t = trials.get(at);
    if (kind == 4) trials.remove(at);
    else
      trials.set(
          at,
          switch (kind) {
            case 5 -> seen(1 - t.version(), t.call(), t.state(), t.behaviour(), t.verdict());
            case 6 -> seen(t.version(), anyCall(), t.state(), t.behaviour(), t.verdict());
            case 7 -> seen(t.version(), t.call(), state(), t.behaviour(), t.verdict());
            case 8 -> seen(t.version(), t.call(), t.state(), behaviour(t.state()), t.verdict());
            default -> seen(t.version(), t.call(), t.state(), t.behaviour(), verdict());
          });
    return claim;
  }

  private static Seen seen(int version, long call, Snapshot state, Behaviour shown, Verdict v) {
    return new Seen(version, call, state, shown, v, true);
  }

  private long anyCall() {
    return 1L + random.nextInt(calls.size());
  }

  private Claim spoilRecord(Claim claim) {
    int at = random.nextInt(calls.size());
    CallRecord call = calls.get(at);
    Snapshot opaque =
        new Snapshot(
            List.of(new HeapNode.Opaque("java.net.Socket", "")), List.of(new Value.Ref(0)));
    calls.set(
        at,
        switch (random.nextInt(3)) {
          case 0 -> record(call.id(), call.before(), new Outcome.Unfinished(), call.after());
          case 1 -> {
            // The trials agree with the incomplete record, so only its loss speaks against it.
            trials.replaceAll(
                t ->
                    t.call() == call.id()
                        ? seen(
                            t.version(),
                            t.call(),
                            t.state(),
                            new Behaviour(t.behaviour().outcome(), opaque),
                            t.verdict())
                        : t);
            yield record(call.id(), call.before(), call.outcome(), opaque);
          }
          default ->
              record(call.id(), call.before(), behaviour(call.before()).outcome(), call.after());
        });
    return claim;
  }

  private Claim spoilClaim(Claim claim) {
    if (claim instanceof Claim.Reproduces c) return new Claim.Reproduces(1 - c.version(), c.call());
    if (claim instanceof Claim.Flips c)
      return random.nextBoolean()
          ? new Claim.FlipsMinimally(c.version(), c.change())
          : new Claim.Flips(c.version(), spoil(c.change()));
    if (claim instanceof Claim.FlipsMinimally c)
      return new Claim.FlipsMinimally(c.version(), spoil(c.change()));
    if (claim instanceof Claim.Reverses c)
      return random.nextBoolean()
          ? new Claim.Reverses(c.version(), c.change(), anyCall())
          : new Claim.Reverses(c.version(), spoilOnly(c.change()), c.other());
    Claim.ChangesExactly c = (Claim.ChangesExactly) claim;
    List<Long> changed = new ArrayList<>(c.changed());
    long id = c.calls().get(random.nextInt(c.calls().size()));
    if (!changed.remove(id)) changed.add(id);
    return new Claim.ChangesExactly(c.from(), c.to(), c.calls(), changed);
  }

  private Change spoilOnly(Change change) {
    return new Change(change.call(), change.joint(), List.of(spoil(change.edits().get(0))));
  }

  private Change spoil(Change change) {
    List<Edit> edits = new ArrayList<>(change.edits());
    if (edits.isEmpty()) return change;
    int at = random.nextInt(edits.size());
    switch (random.nextInt(4)) {
      case 0 -> edits.remove(at);
      case 1 -> edits.add(edits.get(at));
      case 2 -> Collections.reverse(edits);
      default -> edits.set(at, spoil(edits.get(at)));
    }
    return new Change(change.call(), change.joint(), edits);
  }

  private Edit spoil(Edit edit) {
    if (edit instanceof Edit.Text t)
      return random.nextBoolean() ? t.reversed() : new Edit.Text(t.owner(), t.old(), t.old());
    Edit.Splice s = (Edit.Splice) edit;
    return switch (random.nextInt(4)) {
      case 0 -> edit.reversed();
      case 1 -> new Edit.Splice(s.owner(), s.at() + 1, s.old(), s.now());
      case 2 -> new Edit.Splice(s.owner(), s.at(), s.old(), s.old());
      default -> {
        List<Integer> path = new ArrayList<>(s.owner());
        path.add(random.nextInt(3));
        yield new Edit.Splice(path, s.at(), s.old(), s.now());
      }
    };
  }
}
