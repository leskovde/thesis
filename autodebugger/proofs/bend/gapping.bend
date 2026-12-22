import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./gaps.bend as U

# Why untouched gaps do not matter. A watched run commutes with forgetting what
# is in the gaps (`commutes`), so states of which the same is known run alike.
# The real program does the same as a watched run that touched nothing (`quiet`).

def Slots() -> Data:
  List<&2, U.Slot>

def Next() -> Type:
  U.Value -> U.State -> U.Res

# Reading what is known
# ---------------------

def blank_object(o: U.Object) -> U.Object:
  match o:
    case U.Object{j, l, ss}:
      U.Object{j, l, U.blank_slots(ss)}

def slot_blank(ss: Slots(), i: Nat) -> {U.slot(U.blank_slots(ss), i) == U.blank_slot(U.slot(ss, i)) : U.Slot}:
  match ss i:
    case Nil{} i:
      {==}
    case Con{s, t} 0n:
      {==}
    case Con{s, t} 1n+p:
      slot_blank(t, p)

def object_blank(h: U.Heap(), n: Nat) -> {U.object(U.blank(h), n) == blank_object(U.object(h, n)) : U.Object}:
  match h n:
    case Nil{} n:
      {==}
    case Con{U.Object{j, l, ss}, t} 0n:
      {==}
    case Con{U.Object{j, l, ss}, t} 1n+p:
      object_blank(t, p)

def marked_object(o: U.Object) -> Bool:
  match o:
    case U.Object{j, l, ss}:
      U.marked_slots(j, ss)

def object_marked(h: U.Heap(), n: Nat, +e: L.Is(U.marked_heap(h))) -> L.Is(marked_object(U.object(h, n))):
  match h n:
    case Nil{} n:
      {==}
    case Con{U.Object{+j, l, +ss}, +t} 0n:
      L.both_l(U.marked_slots(j, ss), U.marked_heap(t), e)
    case Con{U.Object{+j, l, +ss}, +t} 1n+p:
      object_marked(t, p, L.both_r(U.marked_slots(j, ss), U.marked_heap(t), e))

def slot_marked(+j: Bool, ss: Slots(), i: Nat, +e: L.Is(U.marked_slots(j, ss))) -> L.Is(U.marked_slot(j, U.slot(ss, i))):
  match ss i:
    case Nil{} i:
      {==}
    case Con{+s, +t} 0n:
      L.both_l(U.marked_slot(j, s), U.marked_slots(j, t), e)
    case Con{+s, +t} 1n+p:
      slot_marked(j, t, p, L.both_r(U.marked_slot(j, s), U.marked_slots(j, t), e))

def near_out(o: U.Out) -> Bool:
  match o:
    case U.Returned{v}:
      U.near(v)
    case U.Threw{v}:
      U.near(v)
    case U.Unfinished{}:
      True{}
    case U.Touched{n, i}:
      True{}

def bit_near(b: Bool) -> L.Is(U.near(U.bit(b))):
  match b:
    case True{}:
      {==}
    case False{}:
      {==}

def check_blank(-n: Nat, -i: Nat, nullness: Bool, v: U.Value)
  -> {U.check(True{}, n, i, U.Slot{True{}, nullness, U.hint(nullness, v)})
      == U.check(True{}, n, i, U.Slot{True{}, nullness, v}) : U.Out}:
  match nullness v:
    case False{} v:
      {==}
    case True{} U.Null{}:
      {==}
    case True{} U.Prim{c}:
      {==}
    case True{} U.Ref{c}:
      {==}
    case True{} U.Far{c}:
      {==}

# `a` tells a null check from a load.
def access_blank(a: Bool, j: Bool, -n: Nat, -i: Nat, s: U.Slot, e: L.Is(U.marked_slot(j, s)))
  -> {U.access(a, U.noticed(True{}, j), n, i, U.blank_slot(s)) == U.access(a, U.noticed(True{}, j), n, i, s) : U.Out}:
  match a j s:
    case +a True{} U.Slot{True{}, +k, +v}:
      L.clash({U.access(a, False{}, n, i, U.Slot{True{}, k, U.hint(k, v)})
        == U.access(a, False{}, n, i, U.Slot{True{}, k, v}) : U.Out}, e)
    case a j U.Slot{False{}, k, v}:
      {==}
    case True{} False{} U.Slot{True{}, k, v}:
      check_blank(n, i, k, v)
    case False{} False{} U.Slot{True{}, k, v}:
      {==}

def access_near(a: Bool, j: Bool, -n: Nat, -i: Nat, s: U.Slot, e: L.Is(U.marked_slot(j, s)))
  -> L.Is(near_out(U.access(a, U.noticed(True{}, j), n, i, s))):
  match a j s:
    case +a True{} U.Slot{True{}, k, +v}:
      L.clash(L.Is(near_out(U.access(a, False{}, n, i, U.Slot{True{}, k, v}))), e)
    case True{} True{} U.Slot{False{}, k, v}:
      bit_near(U.is_null(v))
    case True{} False{} U.Slot{False{}, k, v}:
      bit_near(U.is_null(v))
    case False{} True{} U.Slot{False{}, k, v}:
      e
    case False{} False{} U.Slot{False{}, k, v}:
      e
    case True{} False{} U.Slot{True{}, True{}, v}:
      bit_near(U.is_null(v))
    case True{} False{} U.Slot{True{}, False{}, v}:
      {==}
    case False{} False{} U.Slot{True{}, k, v}:
      {==}

def access_object_blank(+a: Bool, o: U.Object, +n: Nat, +i: Nat, +e: L.Is(marked_object(o)))
  -> {U.access(a, U.noticed(True{}, U.is_jdk(blank_object(o))), n, i, U.slot_of(blank_object(o), i))
      == U.access(a, U.noticed(True{}, U.is_jdk(o)), n, i, U.slot_of(o, i)) : U.Out}:
  match o:
    case U.Object{+j, l, +ss}:
      %Equal.sym(U.Slot, U.slot(U.blank_slots(ss), i), U.blank_slot(U.slot(ss, i)), slot_blank(ss, i))
        : {U.access(a, U.noticed(True{}, j), n, i, _) == U.access(a, U.noticed(True{}, j), n, i, U.slot(ss, i)) : U.Out}
      access_blank(a, j, n, i, U.slot(ss, i), slot_marked(j, ss, i, e))

def access_object_near(+a: Bool, o: U.Object, -n: Nat, +i: Nat, +e: L.Is(marked_object(o)))
  -> L.Is(near_out(U.access(a, U.noticed(True{}, U.is_jdk(o)), n, i, U.slot_of(o, i)))):
  match o:
    case U.Object{+j, l, +ss}:
      access_near(a, j, n, i, U.slot(ss, i), slot_marked(j, ss, i, e))

def get_known(+a: Bool, v: U.Value, +i: Nat, s: U.State, +e: L.Is(U.near(v)), +m: L.Is(U.marked(s)))
  -> {U.get(a, True{}, v, i, U.known(s)) == U.get(a, True{}, v, i, s) : U.Out}:
  match v s:
    case U.Null{} U.State{h, u}:
      {==}
    case U.Prim{c} U.State{h, u}:
      {==}
    case U.Ref{+n} U.State{+h, u}:
      %Equal.sym(U.Object, U.object(U.blank(h), n), blank_object(U.object(h, n)), object_blank(h, n))
        : {U.access(a, U.noticed(True{}, U.is_jdk(_)), n, i, U.slot_of(_, i))
            == U.access(a, U.noticed(True{}, U.is_jdk(U.object(h, n))), n, i, U.slot_of(U.object(h, n), i)) : U.Out}
      access_object_blank(a, U.object(h, n), n, i, object_marked(h, n, m))
    case U.Far{+n} U.State{+h, +u}:
      L.clash({U.get(a, True{}, U.Far{n}, i, U.known(U.State{h, u})) == U.get(a, True{}, U.Far{n}, i, U.State{h, u}) : U.Out}, e)

def get_near(+a: Bool, v: U.Value, +i: Nat, s: U.State, +e: L.Is(U.near(v)), +m: L.Is(U.marked(s)))
  -> L.Is(near_out(U.get(a, True{}, v, i, s))):
  match v s:
    case U.Null{} U.State{h, u}:
      {==}
    case U.Prim{c} U.State{h, u}:
      {==}
    case U.Ref{+n} U.State{+h, u}:
      access_object_near(a, U.object(h, n), n, i, object_marked(h, n, m))
    case U.Far{+n} U.State{+h, +u}:
      L.clash(L.Is(near_out(U.get(a, True{}, U.Far{n}, i, U.State{h, u}))), e)

# Writing
# -------

def write_slot_blank(ss: Slots(), i: Nat, -w: U.Value)
  -> {U.write_slot(U.blank_slots(ss), i, w) == U.blank_slots(U.write_slot(ss, i, w)) : Slots()}:
  match ss i:
    case Nil{} i:
      {==}
    case Con{s, t} 0n:
      {==}
    case Con{s, t} 1n+p:
      L.cons(U.Slot, U.blank_slot(s), U.write_slot(U.blank_slots(t), p, w), U.blank_slots(U.write_slot(t, p, w)),
        write_slot_blank(t, p, w))

def write_blank(h: U.Heap(), n: Nat, +i: Nat, -w: U.Value)
  -> {U.write(U.blank(h), n, i, w) == U.blank(U.write(h, n, i, w)) : U.Heap()}:
  match h n:
    case Nil{} n:
      {==}
    case Con{U.Object{+j, +l, +ss}, +t} 0n:
      Equal.cong(Slots(), U.Heap(), xs => U.Object{j, l, xs} <> U.blank(t), U.write_slot(U.blank_slots(ss), i, w),
        U.blank_slots(U.write_slot(ss, i, w)), write_slot_blank(ss, i, w))
    case Con{U.Object{j, l, ss}, t} 1n+p:
      L.cons(U.Object, U.Object{j, l, U.blank_slots(ss)}, U.write(U.blank(t), p, i, w), U.blank(U.write(t, p, i, w)),
        write_blank(t, p, i, w))

def write_slot_marked(+j: Bool, ss: Slots(), i: Nat, -w: U.Value, +e: L.Is(U.near(w)), +m: L.Is(U.marked_slots(j, ss)))
  -> L.Is(U.marked_slots(j, U.write_slot(ss, i, w))):
  match ss i:
    case Nil{} i:
      {==}
    case Con{+s, +t} 0n:
      %Equal.sym(Bool, U.near(w), True{}, e) : L.Is(G.both(_, U.marked_slots(j, t)))
      L.both_r(U.marked_slot(j, s), U.marked_slots(j, t), m)
    case Con{+s, +t} 1n+p:
      L.both_i(U.marked_slot(j, s), U.marked_slots(j, U.write_slot(t, p, w)),
        L.both_l(U.marked_slot(j, s), U.marked_slots(j, t), m),
        write_slot_marked(j, t, p, w, e, L.both_r(U.marked_slot(j, s), U.marked_slots(j, t), m)))

def write_marked(h: U.Heap(), n: Nat, +i: Nat, +w: U.Value, +e: L.Is(U.near(w)), +m: L.Is(U.marked_heap(h)))
  -> L.Is(U.marked_heap(U.write(h, n, i, w))):
  match h n:
    case Nil{} n:
      {==}
    case Con{U.Object{+j, l, +ss}, +t} 0n:
      L.both_i(U.marked_slots(j, U.write_slot(ss, i, w)), U.marked_heap(t),
        write_slot_marked(j, ss, i, w, e, L.both_l(U.marked_slots(j, ss), U.marked_heap(t), m)),
        L.both_r(U.marked_slots(j, ss), U.marked_heap(t), m))
    case Con{U.Object{+j, l, +ss}, +t} 1n+p:
      L.both_i(U.marked_slots(j, ss), U.marked_heap(U.write(t, p, i, w)),
        L.both_l(U.marked_slots(j, ss), U.marked_heap(t), m),
        write_marked(t, p, i, w, e, L.both_r(U.marked_slots(j, ss), U.marked_heap(t), m)))

# Creating
# --------

def size_blank(h: U.Heap()) -> {G.size(U.Object, U.blank(h)) == G.size(U.Object, h) : Nat}:
  match h:
    case Nil{}:
      {==}
    case Con{U.Object{j, l, ss}, t}:
      Equal.cong(Nat, Nat, x => 1n+x, G.size(U.Object, U.blank(t)), G.size(U.Object, t), size_blank(t))

def recorded_blank(vs: U.Vals()) -> {U.blank_slots(U.recorded(vs)) == U.recorded(vs) : Slots()}:
  match vs:
    case Nil{}:
      {==}
    case Con{v, t}:
      L.cons(U.Slot, U.Slot{False{}, True{}, v}, U.blank_slots(U.recorded(t)), U.recorded(t), recorded_blank(t))

def join_blank(h: U.Heap(), +j: Bool, +l: Nat, +vs: U.Vals())
  -> {G.join(U.Object, U.blank(h), [U.Object{j, l, U.recorded(vs)}])
      == U.blank(G.join(U.Object, h, [U.Object{j, l, U.recorded(vs)}])) : U.Heap()}:
  match h:
    case Nil{}:
      Equal.cong(Slots(), U.Heap(), xs => [U.Object{j, l, xs}], U.recorded(vs), U.blank_slots(U.recorded(vs)),
        Equal.sym(Slots(), U.blank_slots(U.recorded(vs)), U.recorded(vs), recorded_blank(vs)))
    case Con{U.Object{k, m, ss}, +t}:
      L.cons(U.Object, U.Object{k, m, U.blank_slots(ss)},
        G.join(U.Object, U.blank(t), [U.Object{j, l, U.recorded(vs)}]),
        U.blank(G.join(U.Object, t, [U.Object{j, l, U.recorded(vs)}])), join_blank(t, j, l, vs))

def recorded_marked(-j: Bool, vs: U.Vals(), +e: L.Is(U.all_near(vs))) -> L.Is(U.marked_slots(j, U.recorded(vs))):
  match vs:
    case Nil{}:
      {==}
    case Con{+v, +t}:
      L.both_i(U.near(v), U.marked_slots(j, U.recorded(t)), L.both_l(U.near(v), U.all_near(t), e),
        recorded_marked(j, t, L.both_r(U.near(v), U.all_near(t), e)))

def join_marked(h: U.Heap(), +j: Bool, +l: Nat, +vs: U.Vals(), +e: L.Is(U.all_near(vs)), +m: L.Is(U.marked_heap(h)))
  -> L.Is(U.marked_heap(G.join(U.Object, h, [U.Object{j, l, U.recorded(vs)}]))):
  match h:
    case Nil{}:
      L.both_i(U.marked_slots(j, U.recorded(vs)), True{}, recorded_marked(j, vs, e), {==})
    case Con{U.Object{+k, o, +ss}, +t}:
      L.both_i(U.marked_slots(k, ss), U.marked_heap(G.join(U.Object, t, [U.Object{j, l, U.recorded(vs)}])),
        L.both_l(U.marked_slots(k, ss), U.marked_heap(t), m),
        join_marked(t, j, l, vs, e, L.both_r(U.marked_slots(k, ss), U.marked_heap(t), m)))

# A step
# ------

def pick_near(vs: U.Vals(), i: Nat, +e: L.Is(U.all_near(vs))) -> L.Is(U.near(U.pick(vs, i))):
  match vs i:
    case Nil{} i:
      {==}
    case Con{+v, +t} 0n:
      L.both_l(U.near(v), U.all_near(t), e)
    case Con{+v, +t} 1n+p:
      pick_near(t, p, L.both_r(U.near(v), U.all_near(t), e))

def locals_near(xs: List<&2, Nat>, +env: U.Vals(), +e: L.Is(U.all_near(env))) -> L.Is(U.all_near(U.locals(xs, env))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(U.near(U.pick(env, x)), U.all_near(U.locals(t, env)), pick_near(env, x, e), locals_near(t, env, e))

def known_res(r: U.Res) -> U.Res:
  match r:
    case U.Res{o, s}:
      U.Res{o, U.known(s)}

def Good(+r: U.Res) -> Data:
  L.Is(G.both(near_out(U.out(r)), U.marked(U.after(r))))

def plus_near(v: U.Value, w: U.Value) -> L.Is(near_out(U.plus(v, w))):
  match v w:
    case U.Null{} w:
      {==}
    case U.Prim{c} U.Null{}:
      {==}
    case U.Prim{c} U.Prim{d}:
      {==}
    case U.Prim{c} U.Ref{d}:
      {==}
    case U.Prim{c} U.Far{d}:
      {==}
    case U.Ref{c} w:
      {==}
    case U.Far{c} w:
      {==}

def put_good(v: U.Value, +i: Nat, +w: U.Value, s: U.State, +e: L.Is(U.near(v)), +f: L.Is(U.near(w)),
    +m: L.Is(U.marked(s))) -> Good(U.put(v, i, w, s)):
  match v s:
    case U.Null{} U.State{h, u}:
      m
    case U.Prim{c} U.State{h, u}:
      m
    case U.Ref{+n} U.State{+h, u}:
      L.both_i(U.near(w), U.marked_heap(U.write(h, n, i, w)), f, write_marked(h, n, i, w, f, m))
    case U.Far{+n} U.State{+h, +u}:
      L.clash(Good(U.put(U.Far{n}, i, w, U.State{h, u})), e)

def put_known(v: U.Value, +i: Nat, +w: U.Value, s: U.State, +e: L.Is(U.near(v)))
  -> {U.put(v, i, w, U.known(s)) == known_res(U.put(v, i, w, s)) : U.Res}:
  match v s:
    case U.Null{} U.State{h, u}:
      {==}
    case U.Prim{c} U.State{h, u}:
      {==}
    case U.Ref{+n} U.State{+h, u}:
      Equal.cong(U.Heap(), U.Res, x => U.Res{U.Returned{w}, U.State{x, Nil{}}}, U.write(U.blank(h), n, i, w),
        U.blank(U.write(h, n, i, w)), write_blank(h, n, i, w))
    case U.Far{+n} U.State{+h, +u}:
      L.clash({U.put(U.Far{n}, i, w, U.known(U.State{h, u})) == known_res(U.put(U.Far{n}, i, w, U.State{h, u})) : U.Res}, e)

def create_good(+j: Bool, +l: Nat, +vs: U.Vals(), s: U.State, +e: L.Is(U.all_near(vs)), +m: L.Is(U.marked(s)))
  -> Good(U.create(j, l, vs, s)):
  match s:
    case U.State{+h, u}:
      join_marked(h, j, l, vs, e, m)

def create_known(+j: Bool, +l: Nat, +vs: U.Vals(), s: U.State)
  -> {U.create(j, l, vs, U.known(s)) == known_res(U.create(j, l, vs, s)) : U.Res}:
  match s:
    case U.State{+h, u}:
      +new = {[U.Object{j, l, U.recorded(vs)}] : U.Heap()}
      %Equal.sym(Nat, G.size(U.Object, U.blank(h)), G.size(U.Object, h), size_blank(h))
        : {U.Res{U.Returned{U.Ref{_}}, U.State{G.join(U.Object, U.blank(h), new), Nil{}}}
            == U.Res{U.Returned{U.Ref{G.size(U.Object, h)}}, U.State{U.blank(G.join(U.Object, h, new)), Nil{}}} : U.Res}
      Equal.cong(U.Heap(), U.Res, x => U.Res{U.Returned{U.Ref{G.size(U.Object, h)}}, U.State{x, Nil{}}},
        G.join(U.Object, U.blank(h), new), U.blank(G.join(U.Object, h, new)), join_blank(h, j, l, vs))

def act_good(step: U.Step, +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)), +m: L.Is(U.marked(s)))
  -> Good(U.act(True{}, step, env, s)):
  match step:
    case U.Local{+x}:
      L.both_i(U.near(U.pick(env, x)), U.marked(s), pick_near(env, x, e), m)
    case U.Number{n}:
      m
    case U.Nothing{}:
      m
    case U.Same{+x, +y}:
      +b = U.identical(U.pick(env, x), U.pick(env, y))
      L.both_i(U.near(U.bit(b)), U.marked(s), bit_near(b), m)
    case U.Plus{+x, +y}:
      +o = U.plus(U.pick(env, x), U.pick(env, y))
      L.both_i(near_out(o), U.marked(s), plus_near(U.pick(env, x), U.pick(env, y)), m)
    case U.New{+j, +l, +xs}:
      create_good(j, l, U.locals(xs, env), s, locals_near(xs, env, e), m)
    case U.Get{+x, +i}:
      L.both_i(near_out(U.get(False{}, True{}, U.pick(env, x), i, s)), U.marked(s),
        get_near(False{}, U.pick(env, x), i, s, pick_near(env, x, e), m), m)
    case U.IsNull{+x, +i}:
      L.both_i(near_out(U.get(True{}, True{}, U.pick(env, x), i, s)), U.marked(s),
        get_near(True{}, U.pick(env, x), i, s, pick_near(env, x, e), m), m)
    case U.Put{+x, +i, +y}:
      put_good(U.pick(env, x), i, U.pick(env, y), s, pick_near(env, x, e), pick_near(env, y, e), m)
    case U.Throw{+x}:
      L.both_i(U.near(U.pick(env, x)), U.marked(s), pick_near(env, x, e), m)

def act_known(step: U.Step, +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)), +m: L.Is(U.marked(s)))
  -> {U.act(True{}, step, env, U.known(s)) == known_res(U.act(True{}, step, env, s)) : U.Res}:
  match step:
    case U.Local{x}:
      {==}
    case U.Number{n}:
      {==}
    case U.Nothing{}:
      {==}
    case U.Same{x, y}:
      {==}
    case U.Plus{x, y}:
      {==}
    case U.New{+j, +l, +xs}:
      create_known(j, l, U.locals(xs, env), s)
    case U.Get{+x, +i}:
      Equal.cong(U.Out, U.Res, o => U.Res{o, U.known(s)}, U.get(False{}, True{}, U.pick(env, x), i, U.known(s)),
        U.get(False{}, True{}, U.pick(env, x), i, s), get_known(False{}, U.pick(env, x), i, s, pick_near(env, x, e), m))
    case U.IsNull{+x, +i}:
      Equal.cong(U.Out, U.Res, o => U.Res{o, U.known(s)}, U.get(True{}, True{}, U.pick(env, x), i, U.known(s)),
        U.get(True{}, True{}, U.pick(env, x), i, s), get_known(True{}, U.pick(env, x), i, s, pick_near(env, x, e), m))
    case U.Put{+x, +i, +y}:
      put_known(U.pick(env, x), i, U.pick(env, y), s, pick_near(env, x, e))
    case U.Throw{x}:
      {==}

# A run
# -----

def GoodNext(-k: Next()) -> Type:
  @+v: U.Value -> @+t: U.State -> @+e: L.Is(U.near(v)) -> @+m: L.Is(U.marked(t)) -> Good(k(v, t))

def KnownNext(-k: Next()) -> Type:
  @+v: U.Value -> @+t: U.State -> @+e: L.Is(U.near(v)) -> @+m: L.Is(U.marked(t))
    -> {k(v, U.known(t)) == known_res(k(v, t)) : U.Res}

def next_good(r: U.Res, -k: Next(), +g: Good(r), a: GoodNext(k)) -> Good(U.next(r, k)):
  match r:
    case U.Res{U.Returned{+v}, +s}:
      a(v, s, L.both_l(U.near(v), U.marked(s), g), L.both_r(U.near(v), U.marked(s), g))
    case U.Res{U.Threw{v}, s}:
      g
    case U.Res{U.Unfinished{}, s}:
      g
    case U.Res{U.Touched{n, i}, s}:
      g

def rescue_good(r: U.Res, -k: Next(), +g: Good(r), a: GoodNext(k)) -> Good(U.rescue(r, k)):
  match r:
    case U.Res{U.Returned{v}, s}:
      g
    case U.Res{U.Threw{+v}, +s}:
      a(v, s, L.both_l(U.near(v), U.marked(s), g), L.both_r(U.near(v), U.marked(s), g))
    case U.Res{U.Unfinished{}, s}:
      g
    case U.Res{U.Touched{n, i}, s}:
      g

# A watched run gets hold of nothing that was not recorded, and leaves every gap
# marked.
def good(fuel: Nat, code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)),
    +m: L.Is(U.marked(s))) -> Good(U.run(True{}, fuel, code, p, env, s)):
  match fuel code:
    case 0n code:
      m
    case 1n+f U.Do{step}:
      act_good(step, env, s, e, m)
    case 1n+f U.Let{+a, +b}:
      +g = f
      next_good(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => good(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))
    case 1n+f U.If{+x, +a, +b}:
      good(f, U.branch(U.truthy(U.pick(env, x)), a, b), p, env, s, e, m)
    case 1n+f U.Call{+n, +xs}:
      good(f, U.body(p, n), p, U.locals(xs, env), s, locals_near(xs, env, e), m)
    case 1n+f U.Try{+a, +b}:
      +g = f
      rescue_good(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => good(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))

def next_known(r: U.Res, -k: Next(), +g: Good(r), a: KnownNext(k))
  -> {U.next(known_res(r), k) == known_res(U.next(r, k)) : U.Res}:
  match r:
    case U.Res{U.Returned{+v}, +s}:
      a(v, s, L.both_l(U.near(v), U.marked(s), g), L.both_r(U.near(v), U.marked(s), g))
    case U.Res{U.Threw{v}, s}:
      {==}
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      {==}

def rescue_known(r: U.Res, -k: Next(), +g: Good(r), a: KnownNext(k))
  -> {U.rescue(known_res(r), k) == known_res(U.rescue(r, k)) : U.Res}:
  match r:
    case U.Res{U.Returned{v}, s}:
      {==}
    case U.Res{U.Threw{+v}, +s}:
      a(v, s, L.both_l(U.near(v), U.marked(s), g), L.both_r(U.near(v), U.marked(s), g))
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      {==}

# Forgetting what is in the gaps before a watched run or after it is the same.
def commutes(fuel: Nat, code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)),
    +m: L.Is(U.marked(s)))
  -> {U.run(True{}, fuel, code, p, env, U.known(s)) == known_res(U.run(True{}, fuel, code, p, env, s)) : U.Res}:
  match fuel code:
    case 0n code:
      {==}
    case 1n+f U.Do{step}:
      act_known(step, env, s, e, m)
    case 1n+f U.Let{+a, +b}:
      +g = f
      %Equal.sym(U.Res, U.run(True{}, g, a, p, env, U.known(s)), known_res(U.run(True{}, g, a, p, env, s)),
          commutes(g, a, p, env, s, e, m))
        : {U.next(_, v => t => U.run(True{}, g, b, p, v <> env, t))
            == known_res(U.next(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t))) : U.Res}
      next_known(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => commutes(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))
    case 1n+f U.If{+x, +a, +b}:
      commutes(f, U.branch(U.truthy(U.pick(env, x)), a, b), p, env, s, e, m)
    case 1n+f U.Call{+n, +xs}:
      commutes(f, U.body(p, n), p, U.locals(xs, env), s, locals_near(xs, env, e), m)
    case 1n+f U.Try{+a, +b}:
      +g = f
      %Equal.sym(U.Res, U.run(True{}, g, a, p, env, U.known(s)), known_res(U.run(True{}, g, a, p, env, s)),
          commutes(g, a, p, env, s, e, m))
        : {U.rescue(_, v => t => U.run(True{}, g, b, p, v <> env, t))
            == known_res(U.rescue(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t))) : U.Res}
      rescue_known(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => commutes(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))

# The real program
# ----------------

def Untouched(r: U.Res) -> Data:
  L.Not(U.touched(U.out(r)))

def QuietNext(-k: Next(), -j: Next()) -> Type:
  @+v: U.Value -> @+t: U.State -> @+q: Untouched(j(v, t)) -> {k(v, t) == j(v, t) : U.Res}

def access_quiet(a: Bool, b: Bool, -n: Nat, -i: Nat, s: U.Slot, +q: L.Not(U.touched(U.access(a, b, n, i, s))))
  -> {U.access(a, False{}, n, i, s) == U.access(a, b, n, i, s) : U.Out}:
  match a b s:
    case a False{} s:
      {==}
    case True{} True{} U.Slot{False{}, k, v}:
      {==}
    case False{} True{} U.Slot{False{}, k, v}:
      {==}
    case True{} True{} U.Slot{True{}, True{}, v}:
      {==}
    case True{} True{} U.Slot{True{}, False{}, v}:
      L.clash2({U.check(False{}, n, i, U.Slot{True{}, False{}, v}) == U.check(True{}, n, i, U.Slot{True{}, False{}, v}) : U.Out}, q)
    case False{} True{} U.Slot{True{}, k, v}:
      L.clash2({U.load(False{}, n, i, U.Slot{True{}, k, v}) == U.load(True{}, n, i, U.Slot{True{}, k, v}) : U.Out}, q)

def get_quiet(+a: Bool, v: U.Value, +i: Nat, s: U.State, +q: L.Not(U.touched(U.get(a, True{}, v, i, s))))
  -> {U.get(a, False{}, v, i, s) == U.get(a, True{}, v, i, s) : U.Out}:
  match v s:
    case U.Null{} s:
      {==}
    case U.Prim{c} s:
      {==}
    case U.Ref{+n} U.State{+h, u}:
      access_quiet(a, U.noticed(True{}, U.is_jdk(U.object(h, n))), n, i, U.slot_of(U.object(h, n), i), q)
    case U.Far{n} U.State{h, u}:
      {==}

def act_quiet(step: U.Step, +env: U.Vals(), +s: U.State, +q: Untouched(U.act(True{}, step, env, s)))
  -> {U.act(False{}, step, env, s) == U.act(True{}, step, env, s) : U.Res}:
  match step:
    case U.Local{x}:
      {==}
    case U.Number{n}:
      {==}
    case U.Nothing{}:
      {==}
    case U.Same{x, y}:
      {==}
    case U.Plus{x, y}:
      {==}
    case U.New{j, l, xs}:
      {==}
    case U.Get{+x, +i}:
      Equal.cong(U.Out, U.Res, o => U.Res{o, s}, U.get(False{}, False{}, U.pick(env, x), i, s),
        U.get(False{}, True{}, U.pick(env, x), i, s), get_quiet(False{}, U.pick(env, x), i, s, q))
    case U.IsNull{+x, +i}:
      Equal.cong(U.Out, U.Res, o => U.Res{o, s}, U.get(True{}, False{}, U.pick(env, x), i, s),
        U.get(True{}, True{}, U.pick(env, x), i, s), get_quiet(True{}, U.pick(env, x), i, s, q))
    case U.Put{x, i, y}:
      {==}
    case U.Throw{x}:
      {==}

def next_untouched(r: U.Res, -j: Next(), q: Untouched(U.next(r, j))) -> Untouched(r):
  match r:
    case U.Res{U.Returned{v}, s}:
      {==}
    case U.Res{U.Threw{v}, s}:
      {==}
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      q

def rescue_untouched(r: U.Res, -j: Next(), q: Untouched(U.rescue(r, j))) -> Untouched(r):
  match r:
    case U.Res{U.Returned{v}, s}:
      {==}
    case U.Res{U.Threw{v}, s}:
      {==}
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      q

def next_quiet(r: U.Res, -k: Next(), -j: Next(), q: Untouched(U.next(r, j)), a: QuietNext(k, j))
  -> {U.next(r, k) == U.next(r, j) : U.Res}:
  match r:
    case U.Res{U.Returned{+v}, +s}:
      a(v, s, q)
    case U.Res{U.Threw{v}, s}:
      {==}
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      {==}

def rescue_quiet(r: U.Res, -k: Next(), -j: Next(), q: Untouched(U.rescue(r, j)), a: QuietNext(k, j))
  -> {U.rescue(r, k) == U.rescue(r, j) : U.Res}:
  match r:
    case U.Res{U.Returned{v}, s}:
      {==}
    case U.Res{U.Threw{+v}, +s}:
      a(v, s, q)
    case U.Res{U.Unfinished{}, s}:
      {==}
    case U.Res{U.Touched{n, i}, s}:
      {==}

# If a watched run touches no gap, the watch made no difference.
def quiet(fuel: Nat, code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State,
    +q: Untouched(U.run(True{}, fuel, code, p, env, s)))
  -> {U.run(False{}, fuel, code, p, env, s) == U.run(True{}, fuel, code, p, env, s) : U.Res}:
  match fuel code:
    case 0n code:
      {==}
    case 1n+f U.Do{step}:
      act_quiet(step, env, s, q)
    case 1n+f U.Let{+a, +b}:
      +g = f
      %Equal.sym(U.Res, U.run(False{}, g, a, p, env, s), U.run(True{}, g, a, p, env, s),
          quiet(g, a, p, env, s,
            next_untouched(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t), q)))
        : {U.next(_, v => t => U.run(False{}, g, b, p, v <> env, t))
            == U.next(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t)) : U.Res}
      next_quiet(U.run(True{}, g, a, p, env, s), v => t => U.run(False{}, g, b, p, v <> env, t),
        v => t => U.run(True{}, g, b, p, v <> env, t), q,
        +v => +t => +q2 => quiet(g, b, p, v <> env, t, q2))
    case 1n+f U.If{+x, +a, +b}:
      quiet(f, U.branch(U.truthy(U.pick(env, x)), a, b), p, env, s, q)
    case 1n+f U.Call{+n, +xs}:
      quiet(f, U.body(p, n), p, U.locals(xs, env), s, q)
    case 1n+f U.Try{+a, +b}:
      +g = f
      %Equal.sym(U.Res, U.run(False{}, g, a, p, env, s), U.run(True{}, g, a, p, env, s),
          quiet(g, a, p, env, s,
            rescue_untouched(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t), q)))
        : {U.rescue(_, v => t => U.run(False{}, g, b, p, v <> env, t))
            == U.rescue(U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t)) : U.Res}
      rescue_quiet(U.run(True{}, g, a, p, env, s), v => t => U.run(False{}, g, b, p, v <> env, t),
        v => t => U.run(True{}, g, b, p, v <> env, t), q,
        +v => +t => +q2 => quiet(g, b, p, v <> env, t, q2))

# Gaps are kept
# -------------

# Every gap of the second state was a gap of the first, with the same content.
def Keeps(-s: U.State, -t: U.State) -> Type:
  @+n: Nat -> @+i: Nat -> @+c: Bool -> @+v: U.Value -> @+e: {U.slot_in(t, n, i) == U.Slot{True{}, c, v} : U.Slot}
    -> {U.slot_in(s, n, i) == U.Slot{True{}, c, v} : U.Slot}

def gap_of(s: U.Slot) -> Bool:
  match s:
    case U.Slot{g, k, v}:
      g

def no_gap(-P: Type, -v: U.Value, -c: Bool, -w: U.Value, e: {U.Slot{False{}, True{}, v} == U.Slot{True{}, c, w} : U.Slot}) -> P:
  L.clash(P, Equal.sym(Bool, True{}, False{}, Equal.sym(Bool, False{}, True{},
    Equal.cong(U.Slot, Bool, x => gap_of(x), U.Slot{False{}, True{}, v}, U.Slot{True{}, c, w}, e))))

def write_slot_keeps(ss: Slots(), i: Nat, -w: U.Value, k: Nat, -c: Bool, -v: U.Value,
    e: {U.slot(U.write_slot(ss, i, w), k) == U.Slot{True{}, c, v} : U.Slot})
  -> {U.slot(ss, k) == U.Slot{True{}, c, v} : U.Slot}:
  match ss i k:
    case Nil{} i k:
      e
    case Con{s, t} 0n 0n:
      no_gap({s == U.Slot{True{}, c, v} : U.Slot}, w, c, v, e)
    case Con{s, t} 0n 1n+q:
      e
    case Con{s, t} 1n+p 0n:
      e
    case Con{s, t} 1n+p 1n+q:
      write_slot_keeps(t, p, w, q, c, v, e)

def write_keeps(h: U.Heap(), n: Nat, +i: Nat, -w: U.Value, k: Nat, +j: Nat, -c: Bool, -v: U.Value,
    e: {U.slot_of(U.object(U.write(h, n, i, w), k), j) == U.Slot{True{}, c, v} : U.Slot})
  -> {U.slot_of(U.object(h, k), j) == U.Slot{True{}, c, v} : U.Slot}:
  match h n k:
    case Nil{} n k:
      e
    case Con{U.Object{d, l, ss}, t} 0n 0n:
      write_slot_keeps(ss, i, w, j, c, v, e)
    case Con{U.Object{d, l, ss}, t} 0n 1n+q:
      e
    case Con{U.Object{d, l, ss}, t} 1n+p 0n:
      e
    case Con{U.Object{d, l, ss}, t} 1n+p 1n+q:
      write_keeps(t, p, i, w, q, j, c, v, e)

def recorded_no_gap(-P: Type, vs: U.Vals(), k: Nat, -c: Bool, -v: U.Value,
    e: {U.slot(U.recorded(vs), k) == U.Slot{True{}, c, v} : U.Slot}) -> P:
  match vs k:
    case Nil{} k:
      no_gap(P, U.Null{}, c, v, e)
    case Con{w, t} 0n:
      no_gap(P, w, c, v, e)
    case Con{w, t} 1n+q:
      recorded_no_gap(P, t, q, c, v, e)

def join_keeps(h: U.Heap(), -d: Bool, -l: Nat, vs: U.Vals(), k: Nat, +j: Nat, -c: Bool, -v: U.Value,
    e: {U.slot_of(U.object(G.join(U.Object, h, [U.Object{d, l, U.recorded(vs)}]), k), j) == U.Slot{True{}, c, v} : U.Slot})
  -> {U.slot_of(U.object(h, k), j) == U.Slot{True{}, c, v} : U.Slot}:
  match h k:
    case Nil{} 0n:
      recorded_no_gap({U.slot(Nil{}, j) == U.Slot{True{}, c, v} : U.Slot}, vs, j, c, v, e)
    case Nil{} 1n+q:
      e
    case Con{o, t} 0n:
      e
    case Con{o, t} 1n+q:
      join_keeps(t, d, l, vs, q, j, c, v, e)

def Hides(s: U.State, t: U.State) -> Data:
  {U.hidden(t) == U.hidden(s) : U.Heap()}

type Kept<-s: U.State, -t: U.State> is Type:
  Kept{slots: Keeps(s, t), hides: Hides(s, t)}

def same_kept(-s: U.State) -> Kept<s, s>:
  Kept{+n => +j => +c => +v => +e => e, {==}}

def then_kept(-s: U.State, -t: U.State, -u: U.State, a: Kept<s, t>, b: Kept<t, u>) -> Kept<s, u>:
  match a b:
    case Kept{f, x} Kept{g, y}:
      Kept{+n => +j => +c => +v => +e => f(n, j, c, v, g(n, j, c, v, e)),
        Equal.trans(U.Heap(), U.hidden(u), U.hidden(t), U.hidden(s), y, x)}

def put_kept(x: U.Value, +i: Nat, +w: U.Value, s: U.State, +e: L.Is(U.near(x)))
  -> Kept<s, U.after(U.put(x, i, w, s))>:
  match x s:
    case U.Null{} s:
      same_kept(s)
    case U.Prim{c} s:
      same_kept(s)
    case U.Ref{+m} U.State{+h, u}:
      Kept{+n => +j => +c => +v => +a => write_keeps(h, m, i, w, n, j, c, v, a), {==}}
    case U.Far{+m} U.State{+h, +u}:
      L.clash(Kept<U.State{h, u}, U.after(U.put(U.Far{m}, i, w, U.State{h, u}))>, e)

def create_kept(-d: Bool, -l: Nat, +vs: U.Vals(), s: U.State) -> Kept<s, U.after(U.create(d, l, vs, s))>:
  match s:
    case U.State{+h, u}:
      Kept{+n => +j => +c => +v => +a => join_keeps(h, d, l, vs, n, j, c, v, a), {==}}

def act_kept(step: U.Step, +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)))
  -> Kept<s, U.after(U.act(True{}, step, env, s))>:
  match step:
    case U.Local{x}:
      same_kept(s)
    case U.Number{n}:
      same_kept(s)
    case U.Nothing{}:
      same_kept(s)
    case U.Same{x, y}:
      same_kept(s)
    case U.Plus{x, y}:
      same_kept(s)
    case U.New{j, l, xs}:
      create_kept(j, l, U.locals(xs, env), s)
    case U.Get{x, i}:
      same_kept(s)
    case U.IsNull{x, i}:
      same_kept(s)
    case U.Put{+x, i, y}:
      put_kept(U.pick(env, x), i, U.pick(env, y), s, pick_near(env, x, e))
    case U.Throw{x}:
      same_kept(s)

def KeptNext(-k: Next()) -> Type:
  @+v: U.Value -> @+t: U.State -> @+e: L.Is(U.near(v)) -> @+m: L.Is(U.marked(t)) -> Kept<t, U.after(k(v, t))>

def next_kept(-s: U.State, r: U.Res, -k: Next(), +g: Good(r), b: Kept<s, U.after(r)>, a: KeptNext(k))
  -> Kept<s, U.after(U.next(r, k))>:
  match r:
    case U.Res{U.Returned{+v}, +t}:
      then_kept(s, t, U.after(k(v, t)), b,
        a(v, t, L.both_l(U.near(v), U.marked(t), g), L.both_r(U.near(v), U.marked(t), g)))
    case U.Res{U.Threw{v}, t}:
      b
    case U.Res{U.Unfinished{}, t}:
      b
    case U.Res{U.Touched{n, i}, t}:
      b

def rescue_kept(-s: U.State, r: U.Res, -k: Next(), +g: Good(r), b: Kept<s, U.after(r)>, a: KeptNext(k))
  -> Kept<s, U.after(U.rescue(r, k))>:
  match r:
    case U.Res{U.Returned{v}, t}:
      b
    case U.Res{U.Threw{+v}, +t}:
      then_kept(s, t, U.after(k(v, t)), b,
        a(v, t, L.both_l(U.near(v), U.marked(t), g), L.both_r(U.near(v), U.marked(t), g)))
    case U.Res{U.Unfinished{}, t}:
      b
    case U.Res{U.Touched{n, i}, t}:
      b

def kept(fuel: Nat, code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State, +e: L.Is(U.all_near(env)),
    +m: L.Is(U.marked(s))) -> Kept<s, U.after(U.run(True{}, fuel, code, p, env, s))>:
  match fuel code:
    case 0n code:
      same_kept(s)
    case 1n+f U.Do{step}:
      act_kept(step, env, s, e)
    case 1n+f U.Let{+a, +b}:
      +g = f
      next_kept(s, U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m), kept(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => kept(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))
    case 1n+f U.If{+x, +a, +b}:
      kept(f, U.branch(U.truthy(U.pick(env, x)), a, b), p, env, s, e, m)
    case 1n+f U.Call{+n, +xs}:
      kept(f, U.body(p, n), p, U.locals(xs, env), s, locals_near(xs, env, e), m)
    case 1n+f U.Try{+a, +b}:
      +g = f
      rescue_kept(s, U.run(True{}, g, a, p, env, s), v => t => U.run(True{}, g, b, p, v <> env, t),
        good(g, a, p, env, s, e, m), kept(g, a, p, env, s, e, m),
        +v => +t => +e2 => +m2 => kept(g, b, p, v <> env, t, L.both_i(U.near(v), U.all_near(env), e2, e), m2))

# What is known decides
# ---------------------

def Changes() -> Data:
  List<&2, U.Change>

def hint_twice(k: Bool, v: U.Value) -> {U.hint(k, U.hint(k, v)) == U.hint(k, v) : U.Value}:
  match k v:
    case False{} v:
      {==}
    case True{} U.Null{}:
      {==}
    case True{} U.Prim{c}:
      {==}
    case True{} U.Ref{c}:
      {==}
    case True{} U.Far{c}:
      {==}

def blank_slots_twice(ss: Slots()) -> {U.blank_slots(U.blank_slots(ss)) == U.blank_slots(ss) : Slots()}:
  match ss:
    case Nil{}:
      {==}
    case Con{U.Slot{True{}, +k, +v}, +t}:
      L.cons2(U.Slot, U.Slot{True{}, k, U.hint(k, U.hint(k, v))}, U.Slot{True{}, k, U.hint(k, v)},
        U.blank_slots(U.blank_slots(t)), U.blank_slots(t),
        Equal.cong(U.Value, U.Slot, x => U.Slot{True{}, k, x}, U.hint(k, U.hint(k, v)), U.hint(k, v), hint_twice(k, v)),
        blank_slots_twice(t))
    case Con{U.Slot{False{}, +k, +v}, +t}:
      L.cons(U.Slot, U.Slot{False{}, k, v}, U.blank_slots(U.blank_slots(t)), U.blank_slots(t), blank_slots_twice(t))

def blank_twice(h: U.Heap()) -> {U.blank(U.blank(h)) == U.blank(h) : U.Heap()}:
  match h:
    case Nil{}:
      {==}
    case Con{U.Object{+j, +l, +ss}, +t}:
      L.cons2(U.Object, U.Object{j, l, U.blank_slots(U.blank_slots(ss))}, U.Object{j, l, U.blank_slots(ss)},
        U.blank(U.blank(t)), U.blank(t),
        Equal.cong(Slots(), U.Object, x => U.Object{j, l, x}, U.blank_slots(U.blank_slots(ss)), U.blank_slots(ss),
          blank_slots_twice(ss)),
        blank_twice(t))

def change_known(a: U.Slot, b: U.Slot) -> {U.change(U.blank_slot(a), U.blank_slot(b)) == U.change(a, b) : U.Change}:
  match a b:
    case U.Slot{True{}, k, v} U.Slot{True{}, m, w}:
      {==}
    case U.Slot{True{}, k, v} U.Slot{False{}, m, w}:
      {==}
    case U.Slot{False{}, k, v} U.Slot{True{}, m, w}:
      {==}
    case U.Slot{False{}, k, v} U.Slot{False{}, m, w}:
      {==}

def change_slots_known(ss: Slots(), ts: Slots(), +xs: Changes(), +ys: Changes(), +e: {xs == ys : Changes()})
  -> {U.change_slots(U.blank_slots(ss), U.blank_slots(ts), xs) == U.change_slots(ss, ts, ys) : Changes()}:
  match ss ts:
    case Nil{} Nil{}:
      e
    case Nil{} Con{b, t}:
      e
    case Con{a, s} Nil{}:
      e
    case Con{+a, +s} Con{+b, +t}:
      L.cons2(U.Change, U.change(U.blank_slot(a), U.blank_slot(b)), U.change(a, b),
        U.change_slots(U.blank_slots(s), U.blank_slots(t), xs), U.change_slots(s, t, ys),
        change_known(a, b), change_slots_known(s, t, xs, ys, e))

def change_heap_known(h: U.Heap(), k: U.Heap())
  -> {U.change_heap(U.blank(h), U.blank(k)) == U.change_heap(h, k) : Changes()}:
  match h k:
    case Nil{} +k:
      Equal.cong(U.Heap(), Changes(), x => U.created(x), U.blank(U.blank(k)), U.blank(k), blank_twice(k))
    case Con{U.Object{j, l, ss}, t} Nil{}:
      {==}
    case Con{U.Object{j, l, +ss}, +s} Con{U.Object{k, m, +ts}, +t}:
      change_slots_known(ss, ts, U.change_heap(U.blank(s), U.blank(t)), U.change_heap(s, t), change_heap_known(s, t))

def changes_known(s: U.State, t: U.State)
  -> {U.changes(U.known(s), U.known(t)) == U.changes(s, t) : Changes()}:
  match s t:
    case U.State{h, u} U.State{k, w}:
      change_heap_known(h, k)

# The same changes, if the same is known before and after.
def same_changes(+s: U.State, +s2: U.State, +t: U.State, +t2: U.State, +a: {U.known(s) == U.known(t) : U.State},
    +b: {U.known(s2) == U.known(t2) : U.State}) -> {U.changes(s, s2) == U.changes(t, t2) : Changes()}:
  %changes_known(s, s2) : {_ == U.changes(t, t2) : Changes()}
  %Equal.sym(U.State, U.known(s), U.known(t), a) : {U.changes(_, U.known(s2)) == U.changes(t, t2) : Changes()}
  %Equal.sym(U.State, U.known(s2), U.known(t2), b) : {U.changes(U.known(t), _) == U.changes(t, t2) : Changes()}
  changes_known(t, t2)

def marked_slot_known(-j: Bool, s: U.Slot) -> {U.marked_slot(j, U.blank_slot(s)) == U.marked_slot(j, s) : Bool}:
  match s:
    case U.Slot{True{}, k, v}:
      {==}
    case U.Slot{False{}, k, v}:
      {==}

def both_eq(-a: Bool, -b: Bool, -c: Bool, -d: Bool, e: {a == b : Bool}, f: {c == d : Bool})
  -> {G.both(a, c) == G.both(b, d) : Bool}:
  %Equal.sym(Bool, a, b, e) : {G.both(_, c) == G.both(b, d) : Bool}
  %Equal.sym(Bool, c, d, f) : {G.both(b, _) == G.both(b, d) : Bool}
  {==}

def marked_slots_known(+j: Bool, ss: Slots())
  -> {U.marked_slots(j, U.blank_slots(ss)) == U.marked_slots(j, ss) : Bool}:
  match ss:
    case Nil{}:
      {==}
    case Con{+s, +t}:
      both_eq(U.marked_slot(j, U.blank_slot(s)), U.marked_slot(j, s), U.marked_slots(j, U.blank_slots(t)),
        U.marked_slots(j, t), marked_slot_known(j, s), marked_slots_known(j, t))

def marked_heap_known(h: U.Heap()) -> {U.marked_heap(U.blank(h)) == U.marked_heap(h) : Bool}:
  match h:
    case Nil{}:
      {==}
    case Con{U.Object{+j, l, +ss}, +t}:
      both_eq(U.marked_slots(j, U.blank_slots(ss)), U.marked_slots(j, ss), U.marked_heap(U.blank(t)), U.marked_heap(t),
        marked_slots_known(j, ss), marked_heap_known(t))

def marked_known(s: U.State) -> {U.marked(U.known(s)) == U.marked(s) : Bool}:
  match s:
    case U.State{h, u}:
      marked_heap_known(h)

def also_marked(+s: U.State, +t: U.State, +a: {U.known(s) == U.known(t) : U.State}, +m: L.Is(U.marked(s)))
  -> L.Is(U.marked(t)):
  %marked_known(t) : L.Is(_)
  %a : L.Is(U.marked(_))
  L.same_true(U.marked(s), U.marked(U.known(s)), Equal.sym(Bool, U.marked(U.known(s)), U.marked(s), marked_known(s)), m)

def gaps_slots_known(ss: Slots(), +x: Nat, +y: Nat, +e: {x == y : Nat})
  -> {U.gaps_slots(U.blank_slots(ss), x) == U.gaps_slots(ss, y) : Nat}:
  match ss:
    case Nil{}:
      e
    case Con{U.Slot{True{}, k, v}, +t}:
      Equal.cong(Nat, Nat, n => 1n+n, U.gaps_slots(U.blank_slots(t), x), U.gaps_slots(t, y), gaps_slots_known(t, x, y, e))
    case Con{U.Slot{False{}, k, v}, +t}:
      gaps_slots_known(t, x, y, e)

def gaps_heap_known(h: U.Heap()) -> {U.gaps_heap(U.blank(h)) == U.gaps_heap(h) : Nat}:
  match h:
    case Nil{}:
      {==}
    case Con{U.Object{j, l, +ss}, +t}:
      gaps_slots_known(ss, U.gaps_heap(U.blank(t)), U.gaps_heap(t), gaps_heap_known(t))

def gaps_known(s: U.State) -> {U.gaps(U.known(s)) == U.gaps(s) : Nat}:
  match s:
    case U.State{h, u}:
      gaps_heap_known(h)

def same_gaps(+s: U.State, +t: U.State, +a: {U.known(s) == U.known(t) : U.State}) -> {U.gaps(s) == U.gaps(t) : Nat}:
  %gaps_known(s) : {_ == U.gaps(t) : Nat}
  %Equal.sym(U.State, U.known(s), U.known(t), a) : {U.gaps(_) == U.gaps(t) : Nat}
  gaps_known(t)

# Two runs
# --------

def runs_known(+fuel: Nat, +code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State, +t: U.State,
    +e: L.Is(U.all_near(env)), +m: L.Is(U.marked(s)), +a: {U.known(s) == U.known(t) : U.State})
  -> {known_res(U.replay(fuel, code, p, env, s)) == known_res(U.replay(fuel, code, p, env, t)) : U.Res}:
  %commutes(fuel, code, p, env, s, e, m) : {_ == known_res(U.replay(fuel, code, p, env, t)) : U.Res}
  %Equal.sym(U.State, U.known(s), U.known(t), a)
    : {U.run(True{}, fuel, code, p, env, _) == known_res(U.replay(fuel, code, p, env, t)) : U.Res}
  commutes(fuel, code, p, env, t, e, also_marked(s, t, a, m))

def out_known(r: U.Res) -> {U.out(known_res(r)) == U.out(r) : U.Out}:
  match r:
    case U.Res{o, s}:
      {==}

def after_known(r: U.Res) -> {U.after(known_res(r)) == U.known(U.after(r)) : U.State}:
  match r:
    case U.Res{o, s}:
      {==}

def same_out(+r: U.Res, +q: U.Res, +e: {known_res(r) == known_res(q) : U.Res}) -> {U.out(r) == U.out(q) : U.Out}:
  %out_known(r) : {_ == U.out(q) : U.Out}
  %Equal.sym(U.Res, known_res(r), known_res(q), e) : {U.out(_) == U.out(q) : U.Out}
  out_known(q)

def same_after(+r: U.Res, +q: U.Res, +e: {known_res(r) == known_res(q) : U.Res})
  -> {U.known(U.after(r)) == U.known(U.after(q)) : U.State}:
  %after_known(r) : {_ == U.known(U.after(q)) : U.State}
  %Equal.sym(U.Res, known_res(r), known_res(q), e) : {U.after(_) == U.known(U.after(q)) : U.State}
  after_known(q)

def alike(+r: U.Res, +q: U.Res, +s: U.State, +t: U.State, +a: {U.known(s) == U.known(t) : U.State},
    +e: {known_res(r) == known_res(q) : U.Res}) -> U.SameRun(s, r, t, q):
  (same_out(r, q, e), same_changes(s, U.after(r), t, U.after(q), a, same_after(r, q, e)))

def other_untouched(+r: U.Res, +q: U.Res, +e: {known_res(r) == known_res(q) : U.Res}, +u: Untouched(r)) -> Untouched(q):
  %same_out(r, q, e) : L.Not(U.touched(_))
  u

def real_alike(+fuel: Nat, +code: U.Code, +p: U.Program(), +env: U.Vals(), +s: U.State, +t: U.State,
    +e: L.Is(U.all_near(env)), +m: L.Is(U.marked(s)), +a: {U.known(s) == U.known(t) : U.State},
    +u: Untouched(U.replay(fuel, code, p, env, s)))
  -> U.SameRun(s, U.replay(fuel, code, p, env, s), t, U.real(fuel, code, p, env, t)):
  +r = U.replay(fuel, code, p, env, s)
  +q = U.replay(fuel, code, p, env, t)
  +k = runs_known(fuel, code, p, env, s, t, e, m, a)
  %Equal.sym(U.Res, U.real(fuel, code, p, env, t), q, quiet(fuel, code, p, env, t, other_untouched(r, q, k, u)))
    : U.SameRun(s, r, t, _)
  alike(r, q, s, t, a, k)

def slots_kept(+n: Nat, +i: Nat, +c: Bool, +v: U.Value, -s: U.State, -t: U.State, k: Kept<s, t>,
    +e: {U.slot_in(t, n, i) == U.Slot{True{}, c, v} : U.Slot}) -> {U.slot_in(s, n, i) == U.Slot{True{}, c, v} : U.Slot}:
  match k:
    case Kept{f, x}:
      f(n, i, c, v, e)

def hidden_kept(-s: U.State, -t: U.State, k: Kept<s, t>) -> Hides(s, t):
  match k:
    case Kept{f, x}:
      x
