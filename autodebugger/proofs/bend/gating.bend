import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./gate.bend as A

# What a history of accepted changes guarantees.

def Accepted(d: A.Decision) -> Data:
  {d == A.Accept{} : A.Decision}

def is_accept(d: A.Decision) -> Bool:
  match d:
    case A.Accept{}:
      True{}
    case A.Stop{w}:
      False{}

def stopped(-P: Type, -w: A.Reason, e: Accepted(A.Stop{w})) -> P:
  L.clash(P, Equal.cong(A.Decision, Bool, is_accept, A.Stop{w}, A.Accept{}, e))

def first_ok(a: A.Decision, -b: A.Decision, e: Accepted(A.and_then(a, b))) -> Accepted(a):
  match a:
    case A.Accept{}:
      {==}
    case A.Stop{w}:
      stopped(Accepted(A.Stop{w}), w, e)

def second_ok(a: A.Decision, -b: A.Decision, e: Accepted(A.and_then(a, b))) -> Accepted(b):
  match a:
    case A.Accept{}:
      e
    case A.Stop{w}:
      stopped(Accepted(b), w, e)

def unless_ok(b: Bool, -w: A.Reason, e: Accepted(A.unless(b, w))) -> L.Is(b):
  match b:
    case False{}:
      stopped(L.Is(False{}), w, e)
    case True{}:
      {==}

# The parts of an accepted report
# -------------------------------

type Parts<-head: Nat, -known: List<&2, Nat>, -r: A.Report> is Data:
  Parts{
    on_head: {A.base_of(r) == head : Nat},
    calls: {A.decide_calls(known, A.calls_of(A.rows_of(r))) == A.Accept{} : A.Decision},
    ratchet: {A.decide_ratchet(A.not_weaker_in(r), A.weakening_approved_in(r)) == A.Accept{} : A.Decision},
    rows: {A.decide_rows(A.rows_of(r)) == A.Accept{} : A.Decision}}

def parts(+head: Nat, +known: L.Nats(), r: A.Report, +e: Accepted(A.decide(head, known, r))) -> Parts<head, known, r>:
  match r:
    case A.Report{+b, +to, +w, +a, +t, +rs}:
      +d5 = A.decide_rows(rs)
      +d4 = A.and_then(A.decide_ratchet(w, a), d5)
      +d3 = A.and_then(A.unless(A.is_yes(t), A.Toothless{}), d4)
      +d2 = A.and_then(A.decide_calls(known, A.calls_of(rs)), d3)
      +e2 = second_ok(A.unless(G.eq(b, head), A.NotOnHead{}), d2, e)
      +e3 = second_ok(A.decide_calls(known, A.calls_of(rs)), d3, e2)
      +e4 = second_ok(A.unless(A.is_yes(t), A.Toothless{}), d4, e3)
      Parts{
        L.eq_sound(b, head, unless_ok(G.eq(b, head), A.NotOnHead{}, first_ok(A.unless(G.eq(b, head), A.NotOnHead{}), d2, e))),
        first_ok(A.decide_calls(known, A.calls_of(rs)), d3, e2),
        first_ok(A.decide_ratchet(w, a), d5, e4),
        second_ok(A.decide_ratchet(w, a), d5, e4)}

def on_head(-head: Nat, -known: L.Nats(), -r: A.Report, ps: Parts<head, known, r>) -> {A.base_of(r) == head : Nat}:
  match ps:
    case Parts{on, calls, ratchet, rows}:
      on

def all_calls(-head: Nat, -known: L.Nats(), -r: A.Report, ps: Parts<head, known, r>)
  -> Accepted(A.decide_calls(known, A.calls_of(A.rows_of(r)))):
  match ps:
    case Parts{on, calls, ratchet, rows}:
      calls

def still_known.at(hit: Bool, +now: L.Nats(), +c: Nat, +x: Nat, +t: L.Nats(), +q: {G.eq(c, x) == hit : Bool},
    +in: L.Is(G.either(hit, G.has(t, c))), +here: L.Is(G.has(now, x)), later: @y: L.Is(G.has(t, c)) -> L.Is(G.has(now, c)))
  -> L.Is(G.has(now, c)):
  match hit:
    case False{}:
      later(in)
    case True{}:
      %Equal.sym(Nat, c, x, L.eq_sound(c, x, q)) : L.Is(G.has(now, _))
      here

def still_known(known: L.Nats(), +now: L.Nats(), +c: Nat, +in: L.Is(G.has(known, c)), +e: Accepted(A.decide_calls(known, now)))
  -> L.Is(G.has(now, c)):
  match known:
    case Nil{}:
      L.clash(L.Is(G.has(now, c)), in)
    case Con{+x, +t}:
      +rest = second_ok(A.unless(G.has(now, x), A.MissingCall{x}), A.decide_calls(t, now), e)
      +here = unless_ok(G.has(now, x), A.MissingCall{x}, first_ok(A.unless(G.has(now, x), A.MissingCall{x}), A.decide_calls(t, now), e))
      still_known.at(G.eq(c, x), now, c, x, t, {==}, in, here, y => still_known(t, now, c, y, rest))

# 1. The ratchet
# --------------

def let_in(w: A.Answer, a: Bool, -S: Data, -B: Data, -allows: A.Contracts(S, B), +base: Nat, +to: Nat, +s: S, +b: B,
    e: Accepted(A.decide_ratchet(w, a)), truth: A.TrueRatchet(S, B, allows, w, base, to),
    +before: {allows(base, s, b) == False{} : Bool}, +since: {allows(to, s, b) == True{} : Bool}) -> L.Is(a):
  match w a:
    case A.Yes{} True{}:
      {==}
    case A.No{} True{}:
      {==}
    case A.Unknown{} True{}:
      {==}
    case A.Yes{} False{}:
      L.clash3(L.Is(False{}), allows(base, s, b), truth(s, b, since), before)
    case A.No{} False{}:
      stopped(L.Is(False{}), A.Weaker{}, e)
    case A.Unknown{} False{}:
      stopped(L.Is(False{}), A.MaybeWeaker{}, e)

def later_let_in(-S: Data, -B: Data, -allows: A.Contracts(S, B), -s: S, -b: B, -r: A.Report, -t: List<&2, A.Report>,
    f: A.LetIn<S, B, allows, s, b, t>) -> A.LetIn<S, B, allows, s, b, r <> t>:
  match f:
    case A.LetIn{i, q, at, y, n, z}:
      A.LetIn{1n+i, q, at, y, n, z}

def ratchet_of(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    -r: A.Report, truth: A.TrueReport(S, B, program, allows, permits, state, r))
  -> A.TrueRatchet(S, B, allows, A.not_weaker_in(r), A.base_of(r), A.to_of(r)):
  match truth:
    case Tuple{w, rows}:
      w

def rows_true(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    -r: A.Report, truth: A.TrueReport(S, B, program, allows, permits, state, r))
  -> A.TrueRows(S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), A.rows_of(r)):
  match truth:
    case Tuple{w, rows}:
      rows

def refused_by(-S: Data, -B: Data, -allows: A.Contracts(S, B), -v: Nat, -w: Nat, -s: S, -b: B, same: {v == w : Nat},
    no: {allows(w, s, b) == False{} : Bool}) -> {allows(v, s, b) == False{} : Bool}:
  %Equal.sym(Nat, v, w, same) : {allows(_, s, b) == False{} : Bool}
  no

def let_in_now(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    +head: Nat, -known: L.Nats(), +r: A.Report, -t: List<&2, A.Report>, +s: S, +b: B,
    ps: Parts<head, known, r>, truth: A.TrueReport(S, B, program, allows, permits, state, r),
    +before: {allows(head, s, b) == False{} : Bool}, +since: {allows(A.to_of(r), s, b) == True{} : Bool})
  -> A.LetIn<S, B, allows, s, b, r <> t>:
  match ps:
    case Parts{+on, calls, ratchet, rows}:
      +was = refused_by(S, B, allows, A.base_of(r), head, s, b, on, before)
      A.LetIn{0n, r, {==},
        let_in(A.not_weaker_in(r), A.weakening_approved_in(r), S, B, allows, A.base_of(r), A.to_of(r), s, b, ratchet,
          ratchet_of(S, B, program, allows, permits, state, r, truth), was, since),
        was, since}

def who_let_in(h: List<&2, A.Report>, says: List<&2, Bool>, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B),
    -permits: A.Permissions(S, B), -state: Nat -> S, +head: Nat, +known: L.Nats(), +s: S, +b: B,
    table: A.Table(S, B, allows, s, b, h, says), passed: A.Passed(h, head, known),
    truth: A.TrueReports(S, B, program, allows, permits, state, h),
    +before: {allows(head, s, b) == False{} : Bool}, +now: {allows(A.last(h, head), s, b) == True{} : Bool})
  -> A.LetIn<S, B, allows, s, b, h>:
  match h says table passed truth:
    case Nil{} _ _ _ _:
      L.clash3(A.LetIn<S, B, allows, s, b, Nil{}>, allows(head, s, b), now, before)
    case Con{+r, +t} Nil{} no _ _:
      Empty.absurd(A.LetIn<S, B, allows, s, b, r <> t>, no)
    case Con{+r, +t} Con{False{}, xs} Tuple{+e, es} Tuple{p, ps} Tuple{q, qs}:
      later_let_in(S, B, allows, s, b, r, t,
        who_let_in(t, xs, S, B, program, allows, permits, state, A.to_of(r), A.calls_of(A.rows_of(r)), s, b, es, ps, qs, e, now))
    case Con{+r, +t} Con{True{}, xs} Tuple{+e, es} Tuple{+p, ps} Tuple{q, qs}:
      let_in_now(S, B, program, allows, permits, state, head, known, r, t, s, b, parts(head, known, r, p), q, before, e)

# Without an approval: whatever is allowed at the end was allowed at the start.

def surely(w: A.Answer, a: Bool, -S: Data, -B: Data, -allows: A.Contracts(S, B), +base: Nat, +to: Nat,
    e: Accepted(A.decide_ratchet(w, a)), +no: L.Not(a), truth: A.TrueRatchet(S, B, allows, w, base, to))
  -> A.NotWeaker(S, B, allows, base, to):
  match w a:
    case A.Yes{} _:
      truth
    case A.No{} False{}:
      stopped(A.NotWeaker(S, B, allows, base, to), A.Weaker{}, e)
    case A.Unknown{} False{}:
      stopped(A.NotWeaker(S, B, allows, base, to), A.MaybeWeaker{}, e)
    case A.No{} True{}:
      L.clash2(A.NotWeaker(S, B, allows, base, to), no)
    case A.Unknown{} True{}:
      L.clash2(A.NotWeaker(S, B, allows, base, to), no)

def one_step(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    +head: Nat, -known: L.Nats(), +r: A.Report, ps: Parts<head, known, r>, truth: A.TrueReport(S, B, program, allows, permits, state, r),
    no: L.Not(A.weakening_approved_in(r)), +s: S, +b: B, now: {allows(A.to_of(r), s, b) == True{} : Bool})
  -> {allows(head, s, b) == True{} : Bool}:
  match ps:
    case Parts{on, calls, ratchet, rows}:
      %on : {allows(_, s, b) == True{} : Bool}
      surely(A.not_weaker_in(r), A.weakening_approved_in(r), S, B, allows, A.base_of(r), A.to_of(r), ratchet, no,
        ratchet_of(S, B, program, allows, permits, state, r, truth), s, b, now)

def never_weaker(h: List<&2, A.Report>, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B),
    -permits: A.Permissions(S, B), -state: Nat -> S, +head: Nat, +known: L.Nats(), +s: S, +b: B,
    passed: A.Passed(h, head, known), truth: A.TrueReports(S, B, program, allows, permits, state, h),
    +no: L.Not(A.weakening_approved(h)), now: {allows(A.last(h, head), s, b) == True{} : Bool})
  -> {allows(head, s, b) == True{} : Bool}:
  match h passed truth:
    case Nil{} _ _:
      now
    case Con{+r, +t} Tuple{+p, ps} Tuple{q, qs}:
      one_step(S, B, program, allows, permits, state, head, known, r, parts(head, known, r, p), q,
        L.either_l(A.weakening_approved_in(r), A.weakening_approved(t), no), s, b,
        never_weaker(t, S, B, program, allows, permits, state, A.to_of(r), A.calls_of(A.rows_of(r)), s, b, ps, qs,
          L.either_r(A.weakening_approved_in(r), A.weakening_approved(t), no), now))

# 2 and 3. What an accepted report says about a call
# --------------------------------------------------

type Change<-S: Data, -B: Data, -program: Nat -> S -> B, -permits: Nat -> S -> B -> B -> Bool, -state: Nat -> S,
    -base: Nat, -to: Nat, -c: Nat> is Data:
  Same{by: {program(base, state(c)) == program(to, state(c)) : B}}
  Allowed{by: {permits(to, state(c), program(base, state(c)), program(to, state(c))) == True{} : Bool}}

type Verdict<-S: Data, -B: Data, -program: Nat -> S -> B, -allows: Nat -> S -> B -> Bool, -permits: Nat -> S -> B -> B -> Bool,
    -state: Nat -> S, -base: Nat, -to: Nat, -c: Nat, -rs: List<&2, A.Row>> is Data:
  ByPerson{yes: L.Is(A.person_approved(rs, c))}
  Fine{holds: {allows(to, state(c), program(to, state(c))) == True{} : Bool},
    change: Change<S, B, program, permits, state, base, to, c>}

def change_of(d: A.Compared, p: A.Answer, -S: Data, -B: Data, -program: A.Programs(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, -base: Nat, -to: Nat, -c: Nat, e: Accepted(A.explained(d, p, c)),
    same: A.Compares(B, d, program(base, state(c)), program(to, state(c))),
    allowed: A.Finds(p, permits(to, state(c), program(base, state(c)), program(to, state(c)))))
  -> Change<S, B, program, permits, state, base, to, c>:
  match d p:
    case A.Equal{} _:
      Same{same}
    case A.Different{} A.Yes{}:
      Allowed{allowed}
    case A.Different{} A.No{}:
      stopped(Change<S, B, program, permits, state, base, to, c>, A.Unexplained{c}, e)
    case A.Different{} A.Unknown{}:
      stopped(Change<S, B, program, permits, state, base, to, c>, A.Unexplained{c}, e)
    case A.NotComparable{} _:
      stopped(Change<S, B, program, permits, state, base, to, c>, A.Incomparable{c}, e)

# The verdict from the row of the call itself.
def here(d: A.Compared, p: A.Answer, h: A.Answer, a: Bool, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B),
    -permits: A.Permissions(S, B), -state: Nat -> S, -base: Nat, -to: Nat, +c: Nat, -t: List<&2, A.Row>,
    e: Accepted(A.decide_row(A.Row{c, d, p, h, a})),
    same: A.Compares(B, d, program(base, state(c)), program(to, state(c))),
    allowed: A.Finds(p, permits(to, state(c), program(base, state(c)), program(to, state(c)))),
    holds: A.Finds(h, allows(to, state(c), program(to, state(c)))))
  -> Verdict<S, B, program, allows, permits, state, base, to, c, A.Row{c, d, p, h, a} <> t>:
  match h a:
    case A.No{} _:
      stopped(Verdict<S, B, program, allows, permits, state, base, to, c, A.Row{c, d, p, A.No{}, a} <> t>, A.Broken{c}, e)
    case A.Unknown{} False{}:
      stopped(Verdict<S, B, program, allows, permits, state, base, to, c, A.Row{c, d, p, A.Unknown{}, False{}} <> t>, A.Unjudged{c}, e)
    case A.Yes{} False{}:
      Fine{holds, change_of(d, p, S, B, program, permits, state, base, to, c, e, same, allowed)}
    case A.Unknown{} True{}:
      ByPerson{L.either_il(G.both(G.eq(c, c), True{}), A.person_approved(t, c), L.both_i(G.eq(c, c), True{}, L.eq_refl(c), {==}))}
    case A.Yes{} True{}:
      ByPerson{L.either_il(G.both(G.eq(c, c), True{}), A.person_approved(t, c), L.both_i(G.eq(c, c), True{}, L.eq_refl(c), {==}))}

def elsewhere(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    -base: Nat, -to: Nat, +c: Nat, +n: Nat, -d: A.Compared, -p: A.Answer, -h: A.Answer, +a: Bool, -t: List<&2, A.Row>,
    v: Verdict<S, B, program, allows, permits, state, base, to, c, t>)
  -> Verdict<S, B, program, allows, permits, state, base, to, c, A.Row{n, d, p, h, a} <> t>:
  match v:
    case Fine{x, y}:
      Fine{x, y}
    case ByPerson{y}:
      ByPerson{L.either_ir(G.both(G.eq(c, n), a), A.person_approved(t, c), y)}

def verdict.at(hit: Bool, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, -base: Nat, -to: Nat, +c: Nat, +n: Nat, +d: A.Compared, +p: A.Answer, +h: A.Answer, +a: Bool, +t: List<&2, A.Row>,
    +q: {G.eq(c, n) == hit : Bool}, in: L.Is(G.either(hit, G.has(A.calls_of(t), c))),
    e: Accepted(A.decide_row(A.Row{n, d, p, h, a})),
    same: A.Compares(B, d, program(base, state(n)), program(to, state(n))),
    allowed: A.Finds(p, permits(to, state(n), program(base, state(n)), program(to, state(n)))),
    holds: A.Finds(h, allows(to, state(n), program(to, state(n)))),
    later: @y: L.Is(G.has(A.calls_of(t), c)) -> Verdict<S, B, program, allows, permits, state, base, to, c, t>)
  -> Verdict<S, B, program, allows, permits, state, base, to, c, A.Row{n, d, p, h, a} <> t>:
  match hit:
    case False{}:
      elsewhere(S, B, program, allows, permits, state, base, to, c, n, d, p, h, a, t, later(in))
    case True{}:
      %Equal.sym(Nat, c, n, L.eq_sound(c, n, q))
        : Verdict<S, B, program, allows, permits, state, base, to, _, A.Row{n, d, p, h, a} <> t>
      here(d, p, h, a, S, B, program, allows, permits, state, base, to, n, t, e, same, allowed, holds)

def verdict(rs: List<&2, A.Row>, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, -base: Nat, -to: Nat, +c: Nat, in: L.Is(G.has(A.calls_of(rs), c)), +e: Accepted(A.decide_rows(rs)),
    truth: A.TrueRows(S, B, program, allows, permits, state, base, to, rs))
  -> Verdict<S, B, program, allows, permits, state, base, to, c, rs>:
  match rs truth:
    case Nil{} _:
      L.clash(Verdict<S, B, program, allows, permits, state, base, to, c, Nil{}>, in)
    case Con{A.Row{+n, +d, +p, +h, +a}, +t} Tuple{Tuple{same, Tuple{allowed, holds}}, rest}:
      +here_ok = first_ok(A.decide_row(A.Row{n, d, p, h, a}), A.decide_rows(t), e)
      +rest_ok = second_ok(A.decide_row(A.Row{n, d, p, h, a}), A.decide_rows(t), e)
      verdict.at(G.eq(c, n), S, B, program, allows, permits, state, base, to, c, n, d, p, h, a, t, {==}, in, here_ok, same, allowed, holds,
        y => verdict(t, S, B, program, allows, permits, state, base, to, c, y, rest_ok, rest))

def judged(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    -head: Nat, -known: L.Nats(), +r: A.Report, +c: Nat, in: L.Is(G.has(A.calls_of(A.rows_of(r)), c)), ps: Parts<head, known, r>,
    truth: A.TrueReport(S, B, program, allows, permits, state, r))
  -> Verdict<S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, A.rows_of(r)>:
  match ps:
    case Parts{on, calls, ratchet, rows}:
      verdict(A.rows_of(r), S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, in, rows,
        rows_true(S, B, program, allows, permits, state, r, truth))

def held(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    +r: A.Report, -c: Nat,
    v: Verdict<S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, A.rows_of(r)>)
  -> A.Held<S, B, program, allows, state, r, c>:
  match v:
    case Fine{h, x}:
      A.Holds{h}
    case ByPerson{y}:
      A.LeftToPerson{y}

# Going back from the last version, one change at a time.

def permitted_so(-S: Data, -B: Data, -program: A.Programs(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    -r: A.Report, -now: Nat, -c: Nat, +same: {program(now, state(c)) == program(A.to_of(r), state(c)) : B},
    by: {permits(A.to_of(r), state(c), program(A.base_of(r), state(c)), program(A.to_of(r), state(c))) == True{} : Bool})
  -> {permits(A.to_of(r), state(c), program(A.base_of(r), state(c)), program(now, state(c))) == True{} : Bool}:
  %Equal.sym(B, program(now, state(c)), program(A.to_of(r), state(c)), same)
    : {permits(A.to_of(r), state(c), program(A.base_of(r), state(c)), _) == True{} : Bool}
  by

def unchanged(-S: Data, -B: Data, -program: A.Programs(S, B), -state: Nat -> S, -base: Nat, -to: Nat, -head: Nat, -now: Nat, -c: Nat,
    on: {base == head : Nat}, y: {program(base, state(c)) == program(to, state(c)) : B},
    same: {program(now, state(c)) == program(to, state(c)) : B}) -> {program(now, state(c)) == program(head, state(c)) : B}:
  %on : {program(now, state(c)) == program(_, state(c)) : B}
  Equal.trans(B, program(now, state(c)), program(to, state(c)), program(base, state(c)), same,
    Equal.sym(B, program(base, state(c)), program(to, state(c)), y))

def first_origin(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    +r: A.Report, -t: List<&2, A.Report>, -head: Nat, -now: Nat, -c: Nat, +on: {A.base_of(r) == head : Nat},
    v: Verdict<S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, A.rows_of(r)>,
    +same: {program(now, state(c)) == program(A.to_of(r), state(c)) : B})
  -> A.Origin<S, B, program, permits, state, r <> t, head, now, c>:
  match v:
    case ByPerson{y}:
      A.Approved{0n, r, {==}, same, y}
    case Fine{h, Allowed{y}}:
      A.Permitted{0n, r, {==}, same, permitted_so(S, B, program, permits, state, r, now, c, same, y)}
    case Fine{h, Same{y}}:
      A.Unchanged{unchanged(S, B, program, state, A.base_of(r), A.to_of(r), head, now, c, on, y, same)}

def later_origin(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S, +r: A.Report,
    -t: List<&2, A.Report>, +head: Nat, -now: Nat, -c: Nat, +on: {A.base_of(r) == head : Nat},
    v: Verdict<S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, A.rows_of(r)>, o: A.Origin<S, B, program, permits, state, t, A.to_of(r), now, c>)
  -> A.Origin<S, B, program, permits, state, r <> t, head, now, c>:
  match o:
    case A.Permitted{i, q, at, since, by}:
      A.Permitted{1n+i, q, at, since, by}
    case A.Approved{i, q, at, since, by}:
      A.Approved{1n+i, q, at, since, by}
    case A.Unchanged{+same}:
      first_origin(S, B, program, allows, permits, state, r, t, head, now, c, on, v, same)

def step(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B), -state: Nat -> S,
    +head: Nat, +known: L.Nats(), +r: A.Report, +t: List<&2, A.Report>, -now: Nat, +c: Nat, in: L.Is(G.has(A.calls_of(A.rows_of(r)), c)),
    +p: Accepted(A.decide(head, known, r)), q: A.TrueReport(S, B, program, allows, permits, state, r),
    o: A.Origin<S, B, program, permits, state, t, A.to_of(r), now, c>)
  -> A.Origin<S, B, program, permits, state, r <> t, head, now, c>:
  later_origin(S, B, program, allows, permits, state, r, t, head, now, c, on_head(head, known, r, parts(head, known, r, p)),
    judged(S, B, program, allows, permits, state, head, known, r, c, in, parts(head, known, r, p), q), o)

def origin(h: List<&2, A.Report>, -S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B),
    -permits: A.Permissions(S, B), -state: Nat -> S, +head: Nat, +known: L.Nats(), +c: Nat, +in: L.Is(G.has(known, c)),
    passed: A.Passed(h, head, known), truth: A.TrueReports(S, B, program, allows, permits, state, h))
  -> A.Origin<S, B, program, permits, state, h, head, A.last(h, head), c>:
  match h passed truth:
    case Nil{} _ _:
      A.Unchanged{{==}}
    case Con{+r, +t} Tuple{+p, ps} Tuple{q, qs}:
      +now = still_known(known, A.calls_of(A.rows_of(r)), c, in, all_calls(head, known, r, parts(head, known, r, p)))
      step(S, B, program, allows, permits, state, head, known, r, t, A.last(t, A.to_of(r)), c, now, p, q,
        origin(t, S, B, program, allows, permits, state, A.to_of(r), A.calls_of(A.rows_of(r)), c, now, ps, qs))

# The same for a call that the first change of the history was compared on.
def origin_since(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, +r: A.Report, +t: List<&2, A.Report>, +head: Nat, +known: L.Nats(), +c: Nat,
    +in: L.Is(G.has(A.calls_of(A.rows_of(r)), c)), passed: A.Passed(r <> t, head, known),
    truth: A.TrueReports(S, B, program, allows, permits, state, r <> t))
  -> A.Origin<S, B, program, permits, state, r <> t, head, A.last(r <> t, head), c>:
  match passed truth:
    case Tuple{+p, ps} Tuple{q, qs}:
      step(S, B, program, allows, permits, state, head, known, r, t, A.last(t, A.to_of(r)), c, in, p, q,
        origin(t, S, B, program, allows, permits, state, A.to_of(r), A.calls_of(A.rows_of(r)), c, in, ps, qs))

# 4. What is unknown
# ------------------

def sure(a: Bool, d: A.Compared, p: A.Answer, h: A.Answer, -c: Nat, e: Accepted(A.decide_row(A.Row{c, d, p, h, a})))
  -> L.Not(G.both(Bool.not(a), A.unsure(d, p, h))):
  match a d p h:
    case True{} _ _ _:
      {==}
    case False{} A.Equal{} _ A.Yes{}:
      {==}
    case False{} A.Equal{} _ A.No{}:
      {==}
    case False{} A.Equal{} _ A.Unknown{}:
      stopped(L.Not(True{}), A.Unjudged{c}, e)
    case False{} A.Different{} A.Yes{} A.Yes{}:
      {==}
    case False{} A.Different{} A.Yes{} A.No{}:
      {==}
    case False{} A.Different{} A.Yes{} A.Unknown{}:
      stopped(L.Not(True{}), A.Unjudged{c}, e)
    case False{} A.Different{} A.No{} A.Yes{}:
      {==}
    case False{} A.Different{} A.No{} A.No{}:
      {==}
    case False{} A.Different{} A.No{} A.Unknown{}:
      stopped(L.Not(True{}), A.Unjudged{c}, e)
    case False{} A.Different{} A.Unknown{} A.Yes{}:
      stopped(L.Not(True{}), A.Unexplained{c}, e)
    case False{} A.Different{} A.Unknown{} A.No{}:
      stopped(L.Not(True{}), A.Broken{c}, e)
    case False{} A.Different{} A.Unknown{} A.Unknown{}:
      stopped(L.Not(True{}), A.Unjudged{c}, e)
    case False{} A.NotComparable{} _ A.Yes{}:
      stopped(L.Not(True{}), A.Incomparable{c}, e)
    case False{} A.NotComparable{} _ A.No{}:
      stopped(L.Not(True{}), A.Broken{c}, e)
    case False{} A.NotComparable{} _ A.Unknown{}:
      stopped(L.Not(True{}), A.Unjudged{c}, e)

def sure_rows(rs: List<&2, A.Row>, +e: Accepted(A.decide_rows(rs))) -> L.Not(A.open_rows(rs)):
  match rs:
    case Nil{}:
      {==}
    case Con{A.Row{+c, +d, +p, +h, +a}, +t}:
      L.either_false(G.both(Bool.not(a), A.unsure(d, p, h)), A.open_rows(t),
        sure(a, d, p, h, c, first_ok(A.decide_row(A.Row{c, d, p, h, a}), A.decide_rows(t), e)),
        sure_rows(t, second_ok(A.decide_row(A.Row{c, d, p, h, a}), A.decide_rows(t), e)))

def sure_ratchet(a: Bool, w: A.Answer, e: Accepted(A.decide_ratchet(w, a))) -> L.Not(G.both(Bool.not(a), A.unsure_ratchet(w))):
  match a w:
    case True{} _:
      {==}
    case False{} A.Yes{}:
      {==}
    case False{} A.No{}:
      {==}
    case False{} A.Unknown{}:
      stopped(L.Not(True{}), A.MaybeWeaker{}, e)

def closed.of(+b: Nat, +to: Nat, +w: A.Answer, +a: Bool, +t: A.Answer, +rs: List<&2, A.Row>, -head: Nat, -known: L.Nats(),
    ps: Parts<head, known, A.Report{b, to, w, a, t, rs}>) -> L.Not(A.open_question(A.Report{b, to, w, a, t, rs})):
  match ps:
    case Parts{on, calls, ratchet, rows}:
      L.either_false(G.both(Bool.not(a), A.unsure_ratchet(w)), A.open_rows(rs), sure_ratchet(a, w, ratchet), sure_rows(rs, rows))

def closed(+head: Nat, +known: L.Nats(), r: A.Report, +e: Accepted(A.decide(head, known, r))) -> L.Not(A.open_question(r)):
  match r:
    case A.Report{+b, +to, +w, +a, +t, +rs}:
      closed.of(b, to, w, a, t, rs, head, known, parts(head, known, A.Report{b, to, w, a, t, rs}, e))

# 5. What contracts settle stays, whatever is permitted
# -----------------------------------------------------

def new_ones_hold(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, -base: Nat, -to: Nat, -c: Nat, -s: S, -b: B, -rs: List<&2, A.Row>, +from: {state(c) == s : S},
    +now: {program(to, s) == b : B}, +no: L.Not(A.person_approved(rs, c)),
    v: Verdict<S, B, program, allows, permits, state, base, to, c, rs>) -> {allows(to, s, b) == True{} : Bool}:
  match v:
    case ByPerson{y}:
      L.clash3({allows(to, s, b) == True{} : Bool}, A.person_approved(rs, c), y, no)
    case Fine{h, x}:
      %now : {allows(to, s, _) == True{} : Bool}
      %from : {allows(to, _, program(to, _)) == True{} : Bool}
      h

def old_ones_hold(-S: Data, -B: Data, -program: A.Programs(S, B), -allows: A.Contracts(S, B), -permits: A.Permissions(S, B),
    -state: Nat -> S, +head: Nat, +known: L.Nats(), +r: A.Report, +c: Nat, +s: S, +b: B, +from: {state(c) == s : S},
    +now: {program(A.to_of(r), s) == b : B}, in: L.Is(G.has(A.calls_of(A.rows_of(r)), c)), ps: Parts<head, known, r>,
    truth: A.TrueReport(S, B, program, allows, permits, state, r),
    +no_weakening: L.Not(A.weakening_approved_in(r)), +not_approved: L.Not(A.person_approved(A.rows_of(r), c)))
  -> {allows(head, s, b) == True{} : Bool}:
  match ps truth:
    case Parts{on, calls, ratchet, rows} Tuple{w, true_rows}:
      %on : {allows(_, s, b) == True{} : Bool}
      surely(A.not_weaker_in(r), A.weakening_approved_in(r), S, B, allows, A.base_of(r), A.to_of(r), ratchet, no_weakening, w, s, b,
        new_ones_hold(S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, s, b, A.rows_of(r), from, now, not_approved,
          verdict(A.rows_of(r), S, B, program, allows, permits, state, A.base_of(r), A.to_of(r), c, in, rows, true_rows)))
