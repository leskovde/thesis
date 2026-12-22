import Base
import ./LAWS.bend as Laws
import ./lemmas.bend as L
import ./graph.bend as G
import ./canonical.bend as C
import ./covering.bend as V
import ./matching.bend as M
import ./observing.bend as O
import ./program.bend as P
import ./snapshot.bend as S
import ./snapshots.bend as Q
import ./recording.bend as R
import ./counting.bend as N
import ./replaying.bend as Y
import ./shapes.bend as H
import ./evidence.bend as E
import ./evidencing.bend as D
import ./gaps.bend as U
import ./gapping.bend as W
import ./stripping.bend as K
import ./joining.bend as J
import ./contrasting.bend as X
import ./limiting.bend as F
import ./gate.bend as T
import ./gating.bend as I

# The proof of every law. The work is in the imported files.

def Laws.same_shape_same_form(m, g, h, matched):
  C.same_shape(m, g, h, matched)

def Laws.same_form_same_shape(g, h, wg, wh, same):
  (M.pairs(G.order(g), G.order(h)), H.form_shape(g, h, wg, wh, same))

def Laws.renumbering_never_matters(xs, g, all):
  Equal.sym(G.Graph, G.canonical(g), G.canonical(G.renumber(xs, g)),
    C.same_shape(M.own(xs, xs), g, G.renumber(xs, g), M.own_iso(xs, g, all)))

def Laws.canonical_idempotent(g, w):
  Laws.renumbering_never_matters(G.order(g), g, V.order_covers(g, w))

def Laws.same_form_same_contents(path, g, h, wg, wh, same):
  O.look_same(path, M.pairs(G.order(g), G.order(h)), g, h, H.form_shape(g, h, wg, wh, same))

def Laws.same_form_same_sharing(p, q, g, h, wg, wh, same):
  O.meet_same(p, q, M.pairs(G.order(g), G.order(h)), g, h, H.form_shape(g, h, wg, wh, same))

def Laws.same_snapshot_shape_same_form(m, s, t, entries, matched):
  Q.same_form(s, t, entries, C.same_shape(m, S.entries(s), S.entries(t), matched))

def Laws.same_snapshot_form_same_entries(s, t, same):
  Q.form_entries(s, t, same)

def Laws.same_snapshot_form_same_shape(s, t, ws, wt, same):
  Laws.same_form_same_shape(S.entries(s), S.entries(t), ws, wt, Q.form_graph(s, t, same))

def Laws.canonical_snapshot_idempotent(s, w):
  Q.same_form(S.canonical(s), s, Q.same_entries_renamed(s, G.order(S.entries(s))),
    (%Q.canonical_entries(s) : {G.canonical(_) == G.canonical(S.entries(s)) : G.Graph}
    Laws.canonical_idempotent(S.entries(s), w)))

def Laws.transparent(fuel, code, p, env, h, w, probes, policy):
  R.transparent(fuel, code, p, env, h, w, probes, P.Recorder{Nil{}, Nil{}, policy})

def told_honest(-xs: R.Xs(), -ts: R.Truths(), -policy: List<&2, Bool>, k: P.Recorder,
    t: R.Told<xs, ts, P.Recorder{Nil{}, Nil{}, policy}, k>) -> P.Honest(P.log(k), ts):
  match k t:
    case P.Recorder{o, l, q} R.Told{+new, opens, +logs, honest}:
      %Equal.sym(R.Entries(), l, new, logs) : P.Honest(_, ts)
      honest

def Laws.faithful(fuel, code, p, env, h, w, probes, policy):
  told_honest(P.crossings(P.run(fuel, code, p, env, h, w)), P.probed(probes, P.calls(fuel, code, p, env, h, w)), policy,
    P.recorder(Laws.session(fuel, code, p, env, h, w, probes, policy)),
    R.honest(fuel, code, p, env, h, w, probes, P.Recorder{Nil{}, Nil{}, policy}))

def Laws.complete_or_declared(fuel, code, p, env, h, w, probes, policy, m, is_probed):
  +ts = P.calls(fuel, code, p, env, h, w)
  +es = Laws.log_of(Laws.session(fuel, code, p, env, h, w, probes, policy))
  Equal.trans(Nat, Nat.add(P.saved(m, es), P.dropped(m, es)), P.times(m, P.probed(probes, ts)), P.times(m, ts),
    N.counted(es, P.probed(probes, ts), m, Laws.faithful(fuel, code, p, env, h, w, probes, policy)),
    N.probed_times(probes, ts, m, is_probed))

def Laws.lossless_snapshot_is_true(h, vs, wf, nothing_lost):
  (M.own(G.order(G.Graph{h, vs}), G.order(G.Graph{h, vs})),
    (%Equal.sym(G.Graph, P.capture(h, vs), G.canonical(G.Graph{h, vs}), K.capture_true(h, vs, wf, nothing_lost))
      : {G.isomorphic(M.own(G.order(G.Graph{h, vs}), G.order(G.Graph{h, vs})), G.Graph{h, vs}, _) == True{} : Bool}
    M.own_iso(G.order(G.Graph{h, vs}), G.Graph{h, vs}, V.order_covers(G.Graph{h, vs}, wf))))

def Laws.complete_records_reproduce(extra, fuel, code, p, env, h, rules, state, probes, policy, wf):
  +w = {P.World{rules, state} : P.Source}
  +ts = P.calls(fuel, code, p, env, h, w)
  Y.log_ok(Laws.log_of(Laws.session(fuel, code, p, env, h, w, probes, policy)), P.probed(probes, ts), Nat.add(extra, fuel), p,
    Laws.faithful(fuel, code, p, env, h, w, probes, policy),
    Y.probed_ok(probes, ts, Nat.add(extra, fuel), p, Y.calls_ok(fuel, code, Nat.add(extra, fuel), extra, p, env, h, w, {==}, {==}, wf)))

def same_after(-r: P.Res, -args: P.Vals(), -q: P.Res, -brgs: P.Vals(), s: Y.Same<r, args, q, brgs>)
  -> P.SameShape(G.Graph{P.heap_after(r), args}, G.Graph{P.heap_after(q), brgs}):
  match s:
    case Y.Same{a, o}:
      a

def same_outcome(-r: P.Res, -args: P.Vals(), -q: P.Res, -brgs: P.Vals(), s: Y.Same<r, args, q, brgs>)
  -> P.SameOutcome(r, q):
  match s:
    case Y.Same{a, o}:
      o

def Laws.reproduced_means_same_state(replay_fuel, fuel, p, m, args, h, w, wf, verdict):
  +r = Laws.real(fuel, p, m, args, h, w)
  same_after(r, args, P.rerun(replay_fuel, p, P.record(m, args, h, r)), G.roots(P.start(P.record(m, args, h, r))),
    Y.reproduced_true(replay_fuel, fuel, p, m, args, h, w, wf, verdict))

def Laws.reproduced_means_same_outcome(replay_fuel, fuel, p, m, args, h, w, wf, verdict):
  +r = Laws.real(fuel, p, m, args, h, w)
  same_outcome(r, args, P.rerun(replay_fuel, p, P.record(m, args, h, r)), G.roots(P.start(P.record(m, args, h, r))),
    Y.reproduced_true(replay_fuel, fuel, p, m, args, h, w, wf, verdict))

def Laws.replay_shows_the_program(gaps, fuel, p, k, g, b, shown, f, fits):
  J.really_same(gaps, fuel, p, k, g, b, f, fits, shown)

def Laws.true_state_fits_the_record(m, args, h, outcome, wf):
  J.true_start(m, args, h, outcome, wf)

def Laws.replays_never_disagree(gaps1, gaps2, fuel1, fuel2, p, k, g, h, same, a, b, first, second):
  +j = E.again(gaps1, fuel1, p, k, g)
  +wf = L.both_l(G.well_formed(g), G.both(E.usable(gaps1, j), E.same_questions(j, k)), J.shows_ok(gaps1, fuel1, p, k, g, a, first))
  J.never_disagree(gaps1, gaps2, fuel1, fuel2, p, k, g, h, a, b, g, (wf, {==}), (wf, same), first, second)

def Laws.accepted_claims_hold(claim, gaps, trials, judge, shows, versions, happened, classified, accepted):
  D.accepted(claim, gaps, trials, judge, shows, versions, happened, classified, accepted)

def Laws.rerun_trials_happened(trials, gaps, fuel, versions, confirmed):
  D.rerun_true(trials, gaps, fuel, versions, confirmed)

def Laws.accepted_claims_hold_for_the_program(claim, gaps, trials, judge, fuel, versions, confirmed, classified, accepted):
  J.accepted_really(claim, gaps, trials, judge, fuel, versions, confirmed, classified, accepted)

def Laws.every_contrast_is_excluded(changes, i, in_range, gaps, trials, judge, shows, versions, happened, classified, v, k, accepted,
    condition, sufficient):
  X.every_contrast(changes, i, gaps, trials, judge, shows, versions, happened, classified, v, k, accepted, in_range, condition, sufficient)

def Laws.same_wrong_states_same_output(S, O, e, wrong1, wrong2, a, b, first, second, same):
  F.same_output(S, O, wrong1, wrong2, a, b, F.compared(S, O, e, wrong1, wrong2, a, b, first, second), same)

def Laws.right_calls_stay_right(S, R, old, new, right, condition, exact, only_there, s, was_right):
  F.stays_right(S, R, s, old, new, right, condition(s), condition, {==}, exact(s), only_there(s), was_right)

def Laws.untouched_gaps_do_not_matter(fuel, code, p, env, s, t, recorded, marked, only, untouched):
  +r = U.replay(fuel, code, p, env, s)
  +q = U.replay(fuel, code, p, env, t)
  +k = W.runs_known(fuel, code, p, env, s, t, recorded, marked, only)
  (W.other_untouched(r, q, k, untouched), W.alike(r, q, s, t, only, k))

def Laws.untouched_replay_shows_the_real_run(fuel, code, p, env, s, t, recorded, marked, only, untouched):
  W.real_alike(fuel, code, p, env, s, t, recorded, marked, only, untouched)

def Laws.same_gap_touched(fuel, code, p, env, s, t, recorded, marked, only):
  W.same_out(U.replay(fuel, code, p, env, s), U.replay(fuel, code, p, env, t),
    W.runs_known(fuel, code, p, env, s, t, recorded, marked, only))

def Laws.gaps_stay(fuel, code, p, env, s, recorded, marked, node, slot, nullness, v, gap):
  W.slots_kept(node, slot, nullness, v, s, U.after(U.replay(fuel, code, p, env, s)), W.kept(fuel, code, p, env, s, recorded, marked),
    gap)

def Laws.hidden_objects_stay(fuel, code, p, env, s, recorded, marked):
  W.hidden_kept(s, U.after(U.replay(fuel, code, p, env, s)), W.kept(fuel, code, p, env, s, recorded, marked))

def Laws.same_number_of_gaps(s, t, only):
  W.same_gaps(s, t, only)

def Laws.only_an_approval_weakens(S, B, program, allows, permits, state, h, head, known, s, b, says, table, passed, truth, before, now):
  I.who_let_in(h, says, S, B, program, allows, permits, state, head, known, s, b, table, passed, truth, before, now)

def Laws.without_approval_never_weaker(S, B, program, allows, permits, state, h, head, known, passed, truth, none):
  s => b => now => I.never_weaker(h, S, B, program, allows, permits, state, head, known, s, b, passed, truth, none, now)

def Laws.no_silent_change(S, B, program, allows, permits, state, r, later, head, known, c, compared, passed, truth):
  I.origin_since(S, B, program, allows, permits, state, r, later, head, known, c, compared, passed, truth)

def Laws.contracts_hold_on_compared_calls(S, B, program, allows, permits, state, head, known, r, c, compared, accepted, truth):
  I.held(S, B, program, allows, permits, state, r, c,
    I.judged(S, B, program, allows, permits, state, head, known, r, c, compared, I.parts(head, known, r, accepted), truth))

def Laws.a_permission_cannot_overrule_a_contract(S, B, program, allows, permits, state, head, known, r, c, s, b, from, behaves, compared,
    accepted, truth, no_weakening, not_approved):
  I.old_ones_hold(S, B, program, allows, permits, state, head, known, r, c, s, b, from, behaves, compared,
    I.parts(head, known, r, accepted), truth, no_weakening, not_approved)

def Laws.unknown_needs_a_person(head, known, r, accepted):
  I.closed(head, known, r, accepted)
