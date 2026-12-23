import Base
import ./graph.bend as G

# The gate that decides whether a change may be merged without a person.
#
# `decide` is the whole decision. It works on plain data: what replaying,
# judging and proving found out. TrueReport says when these findings are true.

# What a judgement or a proof attempt found out.
type Answer is Data:
  Yes{}
  No{}
  Unknown{}

type Compared is Data:
  Equal{}
  Different{}
  NotComparable{}

# One recorded call, replayed on the old and the new version from the state in
# which it started. What the recording says about its end does not occur here.
type Row is Data:
  Row{
    call: Nat,
    compared: Compared,
    permitted: Answer,      # does the change's permission allow this difference?
    contracts: Answer,      # do all new contracts hold for the new behaviour?
    approved: Bool}         # has a person approved this call in this change?

# A change from version `base` to version `to`. A version number stands for the
# program together with its contracts.
type Report is Data:
  Report{
    base: Nat,
    to: Nat,
    not_weaker: Answer,     # does whatever the new contracts allow satisfy the old ones?
    weakening_approved: Bool,
    teeth: Answer,          # does each contract that is new reject a known wrong behaviour?
    rows: List<&2, Row>}

type Reason is Data:
  NotOnHead{}               # it was checked against another version than the current one
  MissingCall{call: Nat}    # a call that an earlier change was compared on is left out
  Toothless{}
  Weaker{}
  MaybeWeaker{}
  Broken{call: Nat}
  Unjudged{call: Nat}
  Incomparable{call: Nat}
  Unexplained{call: Nat}

type Decision is Data:
  Accept{}
  Stop{why: Reason}

# The first of two problems.
def and_then(first: Decision, second: Decision) -> Decision:
  match first:
    case Accept{}:
      second
    case Stop{why}:
      Stop{why}

def unless(ok: Bool, why: Reason) -> Decision:
  match ok:
    case False{}:
      Stop{why}
    case True{}:
      Accept{}

def explained(compared: Compared, permitted: Answer, +call: Nat) -> Decision:
  match compared permitted:
    case Equal{} _:
      Accept{}
    case Different{} Yes{}:
      Accept{}
    case Different{} No{}:
      Stop{Unexplained{call}}
    case Different{} Unknown{}:
      Stop{Unexplained{call}}
    case NotComparable{} _:
      Stop{Incomparable{call}}

# A person can approve what is unexplained or unknown, but not a broken
# contract: then the contract has to change, which is a weakening.
def decide_row(r: Row) -> Decision:
  match r:
    case Row{+c, d, p, No{}, _}:
      Stop{Broken{c}}
    case Row{+c, d, p, Yes{}, True{}}:
      Accept{}
    case Row{+c, d, p, Unknown{}, True{}}:
      Accept{}
    case Row{+c, d, p, Unknown{}, False{}}:
      Stop{Unjudged{c}}
    case Row{+c, d, p, Yes{}, False{}}:
      explained(d, p, c)

def decide_rows(rs: List<&2, Row>) -> Decision:
  match rs:
    case Nil{}:
      Accept{}
    case Con{r, t}:
      and_then(decide_row(r), decide_rows(t))

def decide_ratchet(not_weaker: Answer, approved: Bool) -> Decision:
  match not_weaker approved:
    case Yes{} _:
      Accept{}
    case No{} True{}:
      Accept{}
    case Unknown{} True{}:
      Accept{}
    case No{} False{}:
      Stop{Weaker{}}
    case Unknown{} False{}:
      Stop{MaybeWeaker{}}

def is_yes(a: Answer) -> Bool:
  match a:
    case Yes{}:
      True{}
    case No{}:
      False{}
    case Unknown{}:
      False{}

def call_of(r: Row) -> Nat:
  match r:
    case Row{c, d, p, h, a}:
      c

def calls_of(rs: List<&2, Row>) -> List<&2, Nat>:
  match rs:
    case Nil{}:
      Nil{}
    case Con{r, t}:
      call_of(r) <> calls_of(t)

# Every call in `known` was compared again.
def decide_calls(known: List<&2, Nat>, +now: List<&2, Nat>) -> Decision:
  match known:
    case Nil{}:
      Accept{}
    case Con{+c, t}:
      and_then(unless(G.has(now, c), MissingCall{c}), decide_calls(t, now))

# `head` is the current version, `known` are the calls of the previous change.
def decide(+head: Nat, +known: List<&2, Nat>, r: Report) -> Decision:
  match r:
    case Report{b, to, w, a, t, +rs}:
      and_then(unless(G.eq(b, head), NotOnHead{}), and_then(decide_calls(known, calls_of(rs)),
        and_then(unless(is_yes(t), Toothless{}), and_then(decide_ratchet(w, a), decide_rows(rs)))))

# Histories
# ---------

def base_of(r: Report) -> Nat:
  match r:
    case Report{b, to, w, a, t, rs}:
      b

def to_of(r: Report) -> Nat:
  match r:
    case Report{b, to, w, a, t, rs}:
      to

def rows_of(r: Report) -> List<&2, Row>:
  match r:
    case Report{b, to, w, a, t, rs}:
      rs

def weakening_approved_in(r: Report) -> Bool:
  match r:
    case Report{b, to, w, a, t, rs}:
      a

def not_weaker_in(r: Report) -> Answer:
  match r:
    case Report{b, to, w, a, t, rs}:
      w

# Each change of the history, oldest first, was accepted when its turn came.
def Passed(h: List<&2, Report>, +head: Nat, +known: List<&2, Nat>) -> Data:
  match h:
    case Nil{}:
      Unit
    case Con{+r, t}:
      Sigma<&2, &2, {decide(head, known, r) == Accept{} : Decision}, _ => Passed(t, to_of(r), calls_of(rows_of(r)))>

# The version after a history.
def last(h: List<&2, Report>, head: Nat) -> Nat:
  match h:
    case Nil{}:
      head
    case Con{r, t}:
      last(t, to_of(r))

# When a report is true
# ---------------------
# program(v, s) is what version v does from state s. allows(v, s, b) says whether
# all contracts of version v accept behaviour b from state s. state(c) is where
# the recorded call c started. permits(v, s, a, b) says whether the permission of
# the change that made version v allows a to become b in state s.

def Programs(S: Data, B: Data) -> Type:
  Nat -> S -> B

def Contracts(S: Data, B: Data) -> Type:
  Nat -> S -> B -> Bool

def Permissions(S: Data, B: Data) -> Type:
  Nat -> S -> B -> B -> Bool

# A finding: Yes means that q is true, No that it is false, Unknown nothing.
def Finds(a: Answer, q: Bool) -> Data:
  match a:
    case Yes{}:
      {q == True{} : Bool}
    case No{}:
      {q == False{} : Bool}
    case Unknown{}:
      Unit

# Different and NotComparable promise nothing, so a false alarm does no harm.
def Compares(-B: Data, c: Compared, -a: B, -b: B) -> Data:
  match c:
    case Equal{}:
      {a == b : B}
    case Different{}:
      Unit
    case NotComparable{}:
      Unit

def TrueRow(-S: Data, -B: Data, -program: Programs(S, B), -allows: Contracts(S, B), -permits: Permissions(S, B), -state: Nat -> S,
    +base: Nat, +to: Nat, r: Row) -> Data:
  match r:
    case Row{+c, d, p, h, a}:
      Sigma<&2, &2, Compares(B, d, program(base, state(c)), program(to, state(c))), _ =>
        Sigma<&2, &2, Finds(p, permits(to, state(c), program(base, state(c)), program(to, state(c)))), _ =>
          Finds(h, allows(to, state(c), program(to, state(c))))>>

def TrueRows(-S: Data, -B: Data, -program: Programs(S, B), -allows: Contracts(S, B), -permits: Permissions(S, B), -state: Nat -> S,
    +base: Nat, +to: Nat, rs: List<&2, Row>) -> Data:
  match rs:
    case Nil{}:
      Unit
    case Con{r, t}:
      Sigma<&2, &2, TrueRow(S, B, program, allows, permits, state, base, to, r), _ =>
        TrueRows(S, B, program, allows, permits, state, base, to, t)>

# Contracts `to` are not weaker than contracts `base`: all that they allow was allowed.
def NotWeaker(-S: Data, -B: Data, -allows: Contracts(S, B), +base: Nat, +to: Nat) -> Type:
  @+s: S -> @+b: B -> @now: {allows(to, s, b) == True{} : Bool} -> {allows(base, s, b) == True{} : Bool}

def TrueRatchet(-S: Data, -B: Data, -allows: Contracts(S, B), a: Answer, +base: Nat, +to: Nat) -> Type:
  match a:
    case Yes{}:
      NotWeaker(S, B, allows, base, to)
    case No{}:
      Unit
    case Unknown{}:
      Unit

def And(-A: Type, -B: Type) -> Type:
  Sigma<&1, &1, A, _ => B>

def TrueReport(-S: Data, -B: Data, -program: Programs(S, B), -allows: Contracts(S, B), -permits: Permissions(S, B), -state: Nat -> S,
    +r: Report) -> Type:
  And(TrueRatchet(S, B, allows, not_weaker_in(r), base_of(r), to_of(r)),
    TrueRows(S, B, program, allows, permits, state, base_of(r), to_of(r), rows_of(r)))

def TrueReports(-S: Data, -B: Data, -program: Programs(S, B), -allows: Contracts(S, B), -permits: Permissions(S, B), -state: Nat -> S,
    h: List<&2, Report>) -> Type:
  match h:
    case Nil{}:
      Unit
    case Con{+r, t}:
      And(TrueReport(S, B, program, allows, permits, state, r), TrueReports(S, B, program, allows, permits, state, t))

# What the laws find in a history
# -------------------------------

# r is the i-th change of the history.
def IsAt(h: List<&2, Report>, i: Nat, +r: Report) -> Data:
  match h i:
    case Nil{} _:
      Empty
    case Con{x, t} 0n:
      {x == r : Report}
    case Con{x, t} 1n+j:
      IsAt(t, j, r)

# says lists what the contracts say about b from s after each change.
def Table(-S: Data, -B: Data, -allows: Contracts(S, B), +s: S, +b: B, h: List<&2, Report>, says: List<&2, Bool>) -> Data:
  match h says:
    case Nil{} _:
      Unit
    case Con{r, t} Nil{}:
      Empty
    case Con{r, t} Con{x, xs}:
      Sigma<&2, &2, {allows(to_of(r), s, b) == x : Bool}, _ => Table(S, B, allows, s, b, t, xs)>

# The change of the history that let b in from s, approved as a weakening.
type LetIn<-S: Data, -B: Data, -allows: Nat -> S -> B -> Bool, -s: S, -b: B, -h: List<&2, Report>> is Data:
  LetIn{
    i: Nat,
    r: Report,
    at: IsAt(h, i, r),
    approved: {weakening_approved_in(r) == True{} : Bool},
    not_before: {allows(base_of(r), s, b) == False{} : Bool},
    since: {allows(to_of(r), s, b) == True{} : Bool}}

# A person approved call c in this change.
def person_approved(rs: List<&2, Row>, +c: Nat) -> Bool:
  match rs:
    case Nil{}:
      False{}
    case Con{Row{d, x, p, h, a}, t}:
      G.either(G.both(G.eq(c, d), a), person_approved(t, c))

# Where the behaviour of the version `now` on call c comes from: it is the one of
# the version `head`, or the last change that may have altered it was permitted
# to alter it to just this, or a person approved the call in that change.
type Origin<-S: Data, -B: Data, -program: Nat -> S -> B, -permits: Nat -> S -> B -> B -> Bool, -state: Nat -> S,
    -h: List<&2, Report>, -head: Nat, -now: Nat, -c: Nat> is Data:
  Unchanged{same: {program(now, state(c)) == program(head, state(c)) : B}}
  Permitted{i: Nat, r: Report, at: IsAt(h, i, r),
    since: {program(now, state(c)) == program(to_of(r), state(c)) : B},
    by: {permits(to_of(r), state(c), program(base_of(r), state(c)), program(now, state(c))) == True{} : Bool}}
  Approved{i: Nat, r: Report, at: IsAt(h, i, r),
    since: {program(now, state(c)) == program(to_of(r), state(c)) : B},
    by: {person_approved(rows_of(r), c) == True{} : Bool}}

# Is a finding missing that the decision about a row needs?
def unsure(compared: Compared, permitted: Answer, contracts: Answer) -> Bool:
  match compared permitted contracts:
    case NotComparable{} _ _:
      True{}
    case Equal{} _ Unknown{}:
      True{}
    case Equal{} _ Yes{}:
      False{}
    case Equal{} _ No{}:
      False{}
    case Different{} _ Unknown{}:
      True{}
    case Different{} Unknown{} Yes{}:
      True{}
    case Different{} Unknown{} No{}:
      True{}
    case Different{} Yes{} Yes{}:
      False{}
    case Different{} Yes{} No{}:
      False{}
    case Different{} No{} Yes{}:
      False{}
    case Different{} No{} No{}:
      False{}

def unsure_ratchet(a: Answer) -> Bool:
  match a:
    case Yes{}:
      False{}
    case No{}:
      False{}
    case Unknown{}:
      True{}

# Is a row unsure and not approved by a person?
def open_rows(rs: List<&2, Row>) -> Bool:
  match rs:
    case Nil{}:
      False{}
    case Con{Row{c, d, p, h, a}, t}:
      G.either(G.both(Bool.not(a), unsure(d, p, h)), open_rows(t))

def open_question(r: Report) -> Bool:
  match r:
    case Report{b, to, w, a, t, rs}:
      G.either(G.both(Bool.not(a), unsure_ratchet(w)), open_rows(rs))

# Did a person approve a weakening anywhere in the history?
def weakening_approved(h: List<&2, Report>) -> Bool:
  match h:
    case Nil{}:
      False{}
    case Con{r, t}:
      G.either(weakening_approved_in(r), weakening_approved(t))

# The contracts of version v hold for its behaviour on call c, or a person
# approved the call in this change.
type Held<-S: Data, -B: Data, -program: Nat -> S -> B, -allows: Nat -> S -> B -> Bool, -state: Nat -> S,
    -r: Report, -c: Nat> is Data:
  Holds{by: {allows(to_of(r), state(c), program(to_of(r), state(c))) == True{} : Bool}}
  LeftToPerson{by: {person_approved(rows_of(r), c) == True{} : Bool}}
