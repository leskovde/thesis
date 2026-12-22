import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./program.bend as P
import ./recording.bend as R

# From the honest log to counts per method.

def add_ticks(b: Bool, x: Nat, -y: Nat)
  -> {Nat.add(x, P.tick(b, y)) == P.tick(b, Nat.add(x, y)) : Nat}:
  match b:
    case False{}:
      {==}
    case True{}:
      L.add_succ(x, y)

def tick_add(b: Bool, -x: Nat, -y: Nat) -> {Nat.add(P.tick(b, x), y) == P.tick(b, Nat.add(x, y)) : Nat}:
  match b:
    case False{}:
      {==}
    case True{}:
      {==}

def counted(es: R.Entries(), ts: R.Truths(), +m: Nat, a: P.Honest(es, ts))
  -> {Nat.add(P.saved(m, es), P.dropped(m, es)) == P.times(m, ts) : Nat}:
  match es ts a:
    case Nil{} Nil{} a:
      {==}
    case Nil{} Con{t, tt} a:
      Empty.absurd({0n == P.times(m, t <> tt) : Nat}, a)
    case Con{e, et} Nil{} a:
      Empty.absurd({Nat.add(P.saved(m, e <> et), P.dropped(m, e <> et)) == 0n : Nat}, a)
    case Con{P.Saved{+k}, +et} Con{P.Truth{+n, +args, +h, P.Res{+o, +h2, +s, +xs}}, +tt} Tuple{+x, +y}:
      %Equal.sym(P.Record, k, P.record(n, args, h, P.Res{o, h2, s, xs}), x)
        : {Nat.add(P.saved(m, P.Saved{_} <> et), P.dropped(m, et)) == P.tick(G.eq(m, n), P.times(m, tt)) : Nat}
      %counted(et, tt, m, y)
        : {Nat.add(P.tick(G.eq(m, n), P.saved(m, et)), P.dropped(m, et)) == P.tick(G.eq(m, n), _) : Nat}
      tick_add(G.eq(m, n), P.saved(m, et), P.dropped(m, et))
    case Con{P.Dropped{+d}, +et} Con{P.Truth{+n, +args, +h, +r}, +tt} Tuple{+x, +y}:
      %Equal.sym(Nat, d, n, x)
        : {Nat.add(P.saved(m, et), P.tick(G.eq(m, _), P.dropped(m, et))) == P.tick(G.eq(m, n), P.times(m, tt)) : Nat}
      %counted(et, tt, m, y)
        : {Nat.add(P.saved(m, et), P.tick(G.eq(m, n), P.dropped(m, et))) == P.tick(G.eq(m, n), _) : Nat}
      add_ticks(G.eq(m, n), P.saved(m, et), P.dropped(m, et))

# A probed method is not an unprobed one.
def other_method(b: Bool, +m: Nat, +n: Nat, +probes: L.Nats(), +h: {G.eq(m, n) == b : Bool}, i: L.Is(G.has(probes, m)),
    j: L.Not(G.has(probes, n))) -> L.Not(b):
  match b:
    case False{}:
      {==}
    case True{}:
      L.clash3(L.Not(True{}), G.has(probes, n), (%L.eq_sound(m, n, h) : L.Is(G.has(probes, _)); i), j)

def keep_probed(b: Bool, +m: Nat, +n: Nat, +args: P.Vals(), +h: P.Heap(), +r: P.Res, -ts: R.Truths(), +probes: L.Nats(),
    +i: L.Is(G.has(probes, m)), +hb: {G.has(probes, n) == b : Bool})
  -> {P.times(m, P.keep(b, P.Truth{n, args, h, r}, ts)) == P.tick(G.eq(m, n), P.times(m, ts)) : Nat}:
  match b:
    case False{}:
      %Equal.sym(Bool, G.eq(m, n), False{}, other_method(G.eq(m, n), m, n, probes, {==}, i, hb))
        : {P.times(m, ts) == P.tick(_, P.times(m, ts)) : Nat}
      {==}
    case True{}:
      {==}

def probed_times(+probes: L.Nats(), ts: R.Truths(), +m: Nat, +i: L.Is(G.has(probes, m)))
  -> {P.times(m, P.probed(probes, ts)) == P.times(m, ts) : Nat}:
  match ts:
    case Nil{}:
      {==}
    case Con{P.Truth{+n, +args, +h, +r}, +t}:
      %probed_times(probes, t, m, i)
        : {P.times(m, P.keep(G.has(probes, n), P.Truth{n, args, h, r}, P.probed(probes, t))) == P.tick(G.eq(m, n), _) : Nat}
      keep_probed(G.has(probes, n), m, n, args, h, r, P.probed(probes, t), probes, i, {==})
