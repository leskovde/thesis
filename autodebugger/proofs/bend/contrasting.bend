import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./program.bend as P
import ./evidence.bend as E
import ./evidencing.bend as D

# What several contrasts of one call say about explanations of its outcome.

def hit_not_miss(-P: Type, -x: E.Class, a: {x == E.Hit{} : E.Class}, b: {x == E.Miss{} : E.Class}) -> P:
  L.clash(P, Equal.cong(E.Class, Bool, c => E.same_class(c, E.Miss{}), E.Hit{}, E.Miss{},
    Equal.trans(E.Class, E.Hit{}, x, E.Miss{}, Equal.sym(E.Class, x, E.Hit{}, a), b)))

# The condition cannot hold in a state from which the call hits.
def excluded(holds: Bool, -judge: E.Judge(), -shows: E.Relation(), +p: P.Program(), +k: P.Record, -condition: G.Graph -> Bool, +g: G.Graph,
    +q: {condition(g) == holds : Bool}, suffices: E.Suffices(judge, shows, p, k, condition),
    x: E.Fact(judge, shows, p, k, g, E.Anything{}, Some{E.Hit{}})) -> {condition(g) == False{} : Bool}:
  match holds x:
    case False{} x:
      q
    case True{} Tuple{+b, Tuple{s, Tuple{u, c}}}:
      hit_not_miss({condition(g) == False{} : Bool}, judge(k, g, b), c, suffices(g, b, s, q))

def nth_flips(cs: List<&2, E.Change>, i: Nat, +gaps: Bool, +ts: D.Trials(), +v: Nat, +k: P.Record,
    +e: L.Is(E.all_flip(cs, gaps, ts, v, k)), +r: L.Is(G.lt(i, G.size(E.Change, cs))))
  -> L.Is(G.both(P.same_record(E.call(E.nth(cs, i, k)), k), E.flips(gaps, ts, v, E.nth(cs, i, k)))):
  match cs i:
    case Nil{} i:
      L.clash(L.Is(G.both(P.same_record(E.call(E.unchanged(k)), k), E.flips(gaps, ts, v, E.unchanged(k)))), D.lt_none(i, r))
    case Con{+c, +t} 0n:
      L.both_l(G.both(P.same_record(E.call(c), k), E.flips(gaps, ts, v, c)), E.all_flip(t, gaps, ts, v, k), e)
    case Con{+c, +t} 1n+j:
      nth_flips(t, j, gaps, ts, v, k, L.both_r(G.both(P.same_record(E.call(c), k), E.flips(gaps, ts, v, c)), E.all_flip(t, gaps, ts, v, k), e), r)

def flip_ends(+gaps: Bool, -judge: E.Judge(), -shows: E.Relation(), +p: P.Program(), +c: E.Change, x: E.Flip(gaps, judge, shows, p, c))
  -> E.Ends(judge, shows, p, c, E.Hit{}):
  match x:
    case Tuple{r, Tuple{a, Tuple{m, h}}}:
      h

def every_contrast(+cs: List<&2, E.Change>, +i: Nat, +gaps: Bool, +ts: D.Trials(), -judge: E.Judge(), -shows: E.Relation(),
    +vs: E.Versions(), +hap: E.Happened(ts, shows, vs), +cl: E.Classified(ts, judge), +v: Nat, +k: P.Record,
    +e: L.Is(E.all_flip(cs, gaps, ts, v, k)), +r: L.Is(G.lt(i, G.size(E.Change, cs))), condition: G.Graph -> Bool,
    suffices: E.Suffices(judge, shows, E.version(vs, v), k, condition)) -> {condition(E.state(E.nth(cs, i, k))) == False{} : Bool}:
  +c = E.nth(cs, i, k)
  +both = nth_flips(cs, i, gaps, ts, v, k, e, r)
  +same = P.same_record(E.call(c), k)
  +f = E.flips(gaps, ts, v, c)
  excluded(condition(E.state(c)), judge, shows, E.version(vs, v), k, condition, E.state(c), {==}, suffices,
    (%D.record_sound(E.call(c), k, L.both_l(same, f, both)) : E.Fact(judge, shows, E.version(vs, v), _, E.state(c), E.Anything{}, Some{E.Hit{}})
    flip_ends(gaps, judge, shows, E.version(vs, v), c, D.flips_true(gaps, ts, judge, shows, vs, hap, cl, v, c, L.both_r(same, f, both)))))
