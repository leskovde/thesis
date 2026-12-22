import Base
import ./graph.bend as G

# States with gaps, and programs that run on them with or without a watch.
#
# A gap is a slot of an object (a field, an array element, a static field) whose
# content was not recorded. The real program sees the content. A replay does
# not have it, so a replay is watched: loading out of a gap ends the run.

# Null, a number, a recorded object, or an object that was not recorded.
type Value is Data:
  Null{}
  Prim{code: Nat}
  Ref{node: Nat}
  Far{node: Nat}

# Of a gap it may be known whether the content is null (`nullness`): an object
# that could not be saved is there, but a field that nobody looked at may be null.
type Slot is Data:
  Slot{gap: Bool, nullness: Bool, value: Value}

# Only the code of a JDK object reads its slots, and that code is not watched.
type Object is Data:
  Object{jdk: Bool, label: Nat, slots: List<&2, Slot>}

def Heap() -> Data:
  List<&2, Object>

def Vals() -> Data:
  List<&2, Value>

# The recorded objects, and those that only gaps lead to.
type State is Data:
  State{seen: Heap(), hidden: Heap()}

def seen(s: State) -> Heap():
  match s:
    case State{h, u}:
      h

def hidden(s: State) -> Heap():
  match s:
    case State{h, u}:
      u

# The language
# ------------
# As in program.bend, without crossings. The arguments of the replayed call and
# the static fields are slots of a first object that the code reads like any
# other, so they can be gaps too. Locals hold values that were loaded.

type Step is Data:
  Local{x: Nat}
  Number{n: Nat}
  Nothing{}
  Same{x: Nat, y: Nat}                              # Java's ==, also with null
  Plus{x: Nat, y: Nat}
  New{jdk: Bool, label: Nat, xs: List<&2, Nat>}
  Get{x: Nat, slot: Nat}
  IsNull{x: Nat, slot: Nat}                         # x.slot == null, in one step
  Put{x: Nat, slot: Nat, y: Nat}
  Throw{x: Nat}

type Code is Data:
  Do{step: Step}
  Let{first: Code, then: Code}
  If{x: Nat, yes: Code, no: Code}
  Call{method: Nat, xs: List<&2, Nat>}
  Try{risky: Code, handler: Code}

def Program() -> Data:
  List<&2, Code>

def body(p: Program(), m: Nat) -> Code:
  match p m:
    case Nil{} _:
      Do{Nothing{}}
    case Con{c, t} 0n:
      c
    case Con{c, t} 1n+n:
      body(t, n)

# Slots
# -----

def pick(vs: Vals(), i: Nat) -> Value:
  match vs i:
    case Nil{} _:
      Null{}
    case Con{v, t} 0n:
      v
    case Con{v, t} 1n+p:
      pick(t, p)

def locals(xs: List<&2, Nat>, +env: Vals()) -> Vals():
  match xs:
    case Nil{}:
      Nil{}
    case Con{x, t}:
      pick(env, x) <> locals(t, env)

def recorded(vs: Vals()) -> List<&2, Slot>:
  match vs:
    case Nil{}:
      Nil{}
    case Con{v, t}:
      Slot{False{}, True{}, v} <> recorded(t)

# A slot that does not exist reads as null.
def slot(ss: List<&2, Slot>, i: Nat) -> Slot:
  match ss i:
    case Nil{} _:
      Slot{False{}, True{}, Null{}}
    case Con{s, t} 0n:
      s
    case Con{s, t} 1n+p:
      slot(t, p)

def object(h: Heap(), n: Nat) -> Object:
  match h n:
    case Nil{} _:
      Object{False{}, 0n, Nil{}}
    case Con{o, t} 0n:
      o
    case Con{o, t} 1n+p:
      object(t, p)

def slot_of(o: Object, i: Nat) -> Slot:
  match o:
    case Object{j, l, ss}:
      slot(ss, i)

def slot_in(s: State, n: Nat, i: Nat) -> Slot:
  match s:
    case State{h, u}:
      slot_of(object(h, n), i)

# Writing over a gap makes the slot known, without reading it.
def write_slot(ss: List<&2, Slot>, i: Nat, v: Value) -> List<&2, Slot>:
  match ss i:
    case Nil{} _:
      Nil{}
    case Con{s, t} 0n:
      Slot{False{}, True{}, v} <> t
    case Con{s, t} 1n+p:
      s <> write_slot(t, p, v)

def write(h: Heap(), n: Nat, i: Nat, v: Value) -> Heap():
  match h n:
    case Nil{} _:
      Nil{}
    case Con{Object{j, l, ss}, t} 0n:
      Object{j, l, write_slot(ss, i, v)} <> t
    case Con{o, t} 1n+p:
      o <> write(t, p, i, v)

# Meaning
# -------

# A watched run that loads out of a gap stops there and names the place.
type Out is Data:
  Returned{v: Value}
  Threw{v: Value}
  Unfinished{}
  Touched{node: Nat, slot: Nat}

type Res is Data:
  Res{out: Out, state: State}

def out(r: Res) -> Out:
  match r:
    case Res{o, s}:
      o

def after(r: Res) -> State:
  match r:
    case Res{o, s}:
      s

def is_jdk(o: Object) -> Bool:
  match o:
    case Object{j, l, ss}:
      j

# Loads out of JDK objects go unnoticed.
def noticed(watch: Bool, jdk: Bool) -> Bool:
  G.both(watch, Bool.not(jdk))

def load(noticed: Bool, n: Nat, i: Nat, s: Slot) -> Out:
  match noticed s:
    case True{} Slot{True{}, k, v}:
      Touched{n, i}
    case True{} Slot{False{}, k, v}:
      Returned{v}
    case False{} Slot{g, k, v}:
      Returned{v}

def bit(b: Bool) -> Value:
  match b:
    case True{}:
      Prim{1n}
    case False{}:
      Prim{0n}

def is_null(v: Value) -> Bool:
  match v:
    case Null{}:
      True{}
    case Prim{c}:
      False{}
    case Ref{i}:
      False{}
    case Far{i}:
      False{}

# A null check that needs no more than what is known does not touch the gap.
def check(noticed: Bool, n: Nat, i: Nat, s: Slot) -> Out:
  match noticed s:
    case True{} Slot{True{}, False{}, v}:
      Touched{n, i}
    case True{} Slot{True{}, True{}, v}:
      Returned{bit(is_null(v))}
    case True{} Slot{False{}, k, v}:
      Returned{bit(is_null(v))}
    case False{} Slot{g, k, v}:
      Returned{bit(is_null(v))}

def access(null_check: Bool, noticed: Bool, n: Nat, i: Nat, s: Slot) -> Out:
  match null_check:
    case True{}:
      check(noticed, n, i, s)
    case False{}:
      load(noticed, n, i, s)

def identical(v: Value, w: Value) -> Bool:
  match v w:
    case Null{} Null{}:
      True{}
    case Prim{c} Prim{d}:
      G.eq(c, d)
    case Ref{i} Ref{j}:
      G.eq(i, j)
    case Far{i} Far{j}:
      G.eq(i, j)
    case _ _:
      False{}

def truthy(v: Value) -> Bool:
  match v:
    case Null{}:
      False{}
    case Prim{0n}:
      False{}
    case Prim{1n+c}:
      True{}
    case Ref{i}:
      True{}
    case Far{i}:
      True{}

# Numbers only; anything else throws 0, as does using null as an object.
def plus(v: Value, w: Value) -> Out:
  match v w:
    case Prim{c} Prim{d}:
      Returned{Prim{Nat.add(c, d)}}
    case _ _:
      Threw{Prim{0n}}

# Nothing marks an object that was not recorded: only the slot that leads to it
# is marked.
def get(null_check: Bool, watch: Bool, v: Value, +i: Nat, s: State) -> Out:
  match v s:
    case Null{} s:
      Threw{Prim{0n}}
    case Prim{c} s:
      Threw{Prim{0n}}
    case Ref{+n} State{+h, u}:
      access(null_check, noticed(watch, is_jdk(object(h, n))), n, i, slot_of(object(h, n), i))
    case Far{+n} State{h, +u}:
      access(null_check, False{}, n, i, slot_of(object(u, n), i))

def put(v: Value, i: Nat, +w: Value, s: State) -> Res:
  match v s:
    case Null{} s:
      Res{Threw{Prim{0n}}, s}
    case Prim{c} s:
      Res{Threw{Prim{0n}}, s}
    case Ref{n} State{h, u}:
      Res{Returned{w}, State{write(h, n, i, w), u}}
    case Far{n} State{h, u}:
      Res{Returned{w}, State{h, write(u, n, i, w)}}

def create(jdk: Bool, label: Nat, vs: Vals(), s: State) -> Res:
  match s:
    case State{+h, u}:
      Res{Returned{Ref{G.size(Object, h)}}, State{G.join(Object, h, [Object{jdk, label, recorded(vs)}]), u}}

def act(watch: Bool, step: Step, +env: Vals(), +s: State) -> Res:
  match step:
    case Local{x}:
      Res{Returned{pick(env, x)}, s}
    case Number{n}:
      Res{Returned{Prim{n}}, s}
    case Nothing{}:
      Res{Returned{Null{}}, s}
    case Same{x, y}:
      Res{Returned{bit(identical(pick(env, x), pick(env, y)))}, s}
    case Plus{x, y}:
      Res{plus(pick(env, x), pick(env, y)), s}
    case New{jdk, label, xs}:
      create(jdk, label, locals(xs, env), s)
    case Get{x, i}:
      Res{get(False{}, watch, pick(env, x), i, s), s}
    case IsNull{x, i}:
      Res{get(True{}, watch, pick(env, x), i, s), s}
    case Put{x, i, y}:
      put(pick(env, x), i, pick(env, y), s)
    case Throw{x}:
      Res{Threw{pick(env, x)}, s}

def next(r: Res, k: Value -> State -> Res) -> Res:
  match r:
    case Res{Returned{v}, s}:
      k(v, s)
    case Res{Threw{v}, s}:
      Res{Threw{v}, s}
    case Res{Unfinished{}, s}:
      Res{Unfinished{}, s}
    case Res{Touched{n, i}, s}:
      Res{Touched{n, i}, s}

# A handler catches what the program throws, but no touched gap.
def rescue(r: Res, k: Value -> State -> Res) -> Res:
  match r:
    case Res{Returned{v}, s}:
      Res{Returned{v}, s}
    case Res{Threw{v}, s}:
      k(v, s)
    case Res{Unfinished{}, s}:
      Res{Unfinished{}, s}
    case Res{Touched{n, i}, s}:
      Res{Touched{n, i}, s}

def branch(b: Bool, yes: Code, no: Code) -> Code:
  match b:
    case True{}:
      yes
    case False{}:
      no

# With watch, a replay. Without, the real program.
def run(+watch: Bool, fuel: Nat, code: Code, +p: Program(), +env: Vals(), +s: State) -> Res:
  match fuel code:
    case 0n code:
      Res{Unfinished{}, s}
    case 1n+f Do{step}:
      act(watch, step, env, s)
    case 1n+f Let{a, +b}:
      +g = f
      next(run(watch, g, a, p, env, s), +v => +t => run(watch, g, b, p, v <> env, t))
    case 1n+f If{x, a, b}:
      run(watch, f, branch(truthy(pick(env, x)), a, b), p, env, s)
    case 1n+f Call{m, xs}:
      run(watch, f, body(p, m), p, locals(xs, env), s)
    case 1n+f Try{a, +b}:
      +g = f
      rescue(run(watch, g, a, p, env, s), +v => +t => run(watch, g, b, p, v <> env, t))

def replay(+fuel: Nat, +code: Code, +p: Program(), +env: Vals(), +s: State) -> Res:
  run(True{}, fuel, code, p, env, s)

def real(+fuel: Nat, +code: Code, +p: Program(), +env: Vals(), +s: State) -> Res:
  run(False{}, fuel, code, p, env, s)

# What the laws speak about
# -------------------------

# What is left of a gap's content: whether it is null, if that is known.
def hint(nullness: Bool, v: Value) -> Value:
  match nullness v:
    case False{} v:
      Null{}
    case True{} Null{}:
      Null{}
    case True{} Prim{c}:
      Prim{0n}
    case True{} Ref{i}:
      Prim{0n}
    case True{} Far{i}:
      Prim{0n}

# What is known of a state: gaps lose their content, and what only gaps lead to
# is dropped. Two states differ only in gaps if the same is known of them.
def blank_slot(s: Slot) -> Slot:
  match s:
    case Slot{True{}, +k, v}:
      Slot{True{}, k, hint(k, v)}
    case Slot{False{}, k, v}:
      Slot{False{}, k, v}

def blank_slots(ss: List<&2, Slot>) -> List<&2, Slot>:
  match ss:
    case Nil{}:
      Nil{}
    case Con{s, t}:
      blank_slot(s) <> blank_slots(t)

def blank(h: Heap()) -> Heap():
  match h:
    case Nil{}:
      Nil{}
    case Con{Object{j, l, ss}, t}:
      Object{j, l, blank_slots(ss)} <> blank(t)

def known(s: State) -> State:
  match s:
    case State{h, u}:
      State{blank(h), Nil{}}

def touched(o: Out) -> Bool:
  match o:
    case Returned{v}:
      False{}
    case Threw{v}:
      False{}
    case Unfinished{}:
      False{}
    case Touched{n, i}:
      True{}

# Every gap is marked where a watched run will notice it: no slot without a mark
# leads to an object that was not recorded, and no JDK object has a gap. A JDK
# object that has one must itself be left out, behind a gap.
def near(v: Value) -> Bool:
  match v:
    case Null{}:
      True{}
    case Prim{c}:
      True{}
    case Ref{i}:
      True{}
    case Far{i}:
      False{}

def all_near(vs: Vals()) -> Bool:
  match vs:
    case Nil{}:
      True{}
    case Con{v, t}:
      G.both(near(v), all_near(t))

def marked_slot(jdk: Bool, s: Slot) -> Bool:
  match s:
    case Slot{True{}, k, v}:
      Bool.not(jdk)
    case Slot{False{}, k, v}:
      near(v)

def marked_slots(+jdk: Bool, ss: List<&2, Slot>) -> Bool:
  match ss:
    case Nil{}:
      True{}
    case Con{s, t}:
      G.both(marked_slot(jdk, s), marked_slots(jdk, t))

def marked_heap(h: Heap()) -> Bool:
  match h:
    case Nil{}:
      True{}
    case Con{Object{j, l, ss}, t}:
      G.both(marked_slots(j, ss), marked_heap(t))

def marked(s: State) -> Bool:
  match s:
    case State{h, u}:
      marked_heap(h)

# How many gaps a state has.
def gaps_slots(ss: List<&2, Slot>, rest: Nat) -> Nat:
  match ss:
    case Nil{}:
      rest
    case Con{Slot{True{}, k, v}, t}:
      1n+gaps_slots(t, rest)
    case Con{Slot{False{}, k, v}, t}:
      gaps_slots(t, rest)

def gaps_heap(h: Heap()) -> Nat:
  match h:
    case Nil{}:
      0n
    case Con{Object{j, l, ss}, t}:
      gaps_slots(ss, gaps_heap(t))

def gaps(s: State) -> Nat:
  match s:
    case State{h, u}:
      gaps_heap(h)

# What a run changed: for every slot of the objects that existed before, and for
# the objects that it created (which have no gaps). `Filled` is a write over a gap, whose old content
# nobody knows.
type Change is Data:
  Kept{}
  Changed{old: Value, new: Value}
  Filled{new: Value}
  Created{object: Object}

def compared(same: Bool, old: Value, new: Value) -> Change:
  match same:
    case True{}:
      Kept{}
    case False{}:
      Changed{old, new}

def change(before: Slot, after: Slot) -> Change:
  match before after:
    case Slot{g, k, v} Slot{True{}, m, w}:
      Kept{}
    case Slot{True{}, k, v} Slot{False{}, m, w}:
      Filled{w}
    case Slot{False{}, k, +v} Slot{False{}, m, +w}:
      compared(identical(v, w), v, w)

def change_slots(before: List<&2, Slot>, after: List<&2, Slot>, rest: List<&2, Change>) -> List<&2, Change>:
  match before after:
    case Con{a, s} Con{b, t}:
      change(a, b) <> change_slots(s, t, rest)
    case _ _:
      rest

def created(h: Heap()) -> List<&2, Change>:
  match h:
    case Nil{}:
      Nil{}
    case Con{o, t}:
      Created{o} <> created(t)

def change_heap(before: Heap(), after: Heap()) -> List<&2, Change>:
  match before after:
    case Nil{} h:
      created(blank(h))
    case Con{o, t} Nil{}:
      Nil{}
    case Con{Object{j, l, ss}, s} Con{Object{k, m, ts}, t}:
      change_slots(ss, ts, change_heap(s, t))

def changes(before: State, after: State) -> List<&2, Change>:
  match before after:
    case State{h, u} State{k, w}:
      change_heap(h, k)

# Run r from s and run q from t end alike and change the same.
def SameRun(+s: State, +r: Res, +t: State, +q: Res) -> Data:
  Sigma<&2, &2, {out(r) == out(q) : Out}, _ => {changes(s, after(r)) == changes(t, after(q)) : List<&2, Change>}>
