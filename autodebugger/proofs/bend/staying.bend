import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./covering.bend as V
import ./fuel.bend as F
import ./program.bend as P
import ./recording.bend as R

# A run never makes a reference to an object that does not exist.

def le_lt(i: Nat, a: Nat, b: Nat, e: L.Is(G.lt(i, a)), f: L.Is(G.lt(a, 1n+b))) -> L.Is(G.lt(i, b)):
  match i a b:
    case i 0n b:
      L.clash(L.Is(G.lt(i, b)), F.lt_none(i, e))
    case i 1n+c 0n:
      L.clash(L.Is(G.lt(i, 0n)), L.lt_zero(c, f))
    case 0n 1n+c 1n+d:
      {==}
    case 1n+j 1n+c 1n+d:
      le_lt(j, c, d, e, f)

def le_refl(a: Nat) -> L.Is(G.lt(a, 1n+a)):
  match a:
    case 0n:
      {==}
    case 1n+p:
      le_refl(p)

def le_trans(a: Nat, b: Nat, c: Nat, e: L.Is(G.lt(a, 1n+b)), f: L.Is(G.lt(b, 1n+c))) -> L.Is(G.lt(a, 1n+c)):
  match a b c:
    case 0n b c:
      {==}
    case 1n+x 0n c:
      L.clash(L.Is(G.lt(x, c)), L.lt_zero(x, e))
    case 1n+x 1n+y 0n:
      L.clash(L.Is(G.lt(x, 0n)), L.lt_zero(y, f))
    case 1n+x 1n+y 1n+z:
      le_trans(x, y, z, e, f)

def le_more(a: Nat) -> L.Is(G.lt(a, 1n+(1n+a))):
  match a:
    case 0n:
      {==}
    case 1n+p:
      le_more(p)

def bounded_more(vs: P.Vals(), +n: Nat, +m: Nat, +b: L.Is(G.bounded(vs, n)), +e: L.Is(G.lt(n, 1n+m)))
  -> L.Is(G.bounded(vs, m)):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      bounded_more(t, n, m, b, e)
    case Con{G.Prim{c}, t}:
      bounded_more(t, n, m, b, e)
    case Con{G.Ref{+i}, +t}:
      L.both_i(G.lt(i, m), G.bounded(t, m), le_lt(i, n, m, L.both_l(G.lt(i, n), G.bounded(t, n), b), e),
        bounded_more(t, n, m, L.both_r(G.lt(i, n), G.bounded(t, n), b), e))

def bounded_nodes_more(ns: P.Heap(), +n: Nat, +m: Nat, +b: L.Is(G.bounded_nodes(ns, n)), +e: L.Is(G.lt(n, 1n+m)))
  -> L.Is(G.bounded_nodes(ns, m)):
  match ns:
    case Nil{}:
      {==}
    case Con{G.Node{l, +vs}, +t}:
      L.both_i(G.bounded(vs, m), G.bounded_nodes(t, m),
        bounded_more(vs, n, m, L.both_l(G.bounded(vs, n), G.bounded_nodes(t, n), b), e),
        bounded_nodes_more(t, n, m, L.both_r(G.bounded(vs, n), G.bounded_nodes(t, n), b), e))

def ref_cons(+i: Nat, -vs: P.Vals(), +n: Nat, a: L.Is(G.bounded([G.Ref{i}], n)), b: L.Is(G.bounded(vs, n)))
  -> L.Is(G.bounded(G.Ref{i} <> vs, n)):
  L.both_i(G.lt(i, n), G.bounded(vs, n), L.both_l(G.lt(i, n), True{}, a), b)

# One value and a list.
def bounded_cons(v: G.Value, -vs: P.Vals(), +n: Nat, a: L.Is(G.bounded([v], n)), b: L.Is(G.bounded(vs, n)))
  -> L.Is(G.bounded(v <> vs, n)):
  match v:
    case G.Null{}:
      b
    case G.Prim{c}:
      b
    case G.Ref{+i}:
      ref_cons(i, vs, n, a, b)

def bounded_head(v: G.Value, -vs: P.Vals(), +n: Nat, +e: L.Is(G.bounded(v <> vs, n))) -> L.Is(G.bounded([v], n)):
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      {==}
    case G.Ref{+i}:
      L.both_i(G.lt(i, n), True{}, L.both_l(G.lt(i, n), G.bounded(vs, n), e), {==})

def bounded_tail(v: G.Value, -vs: P.Vals(), +n: Nat, +e: L.Is(G.bounded(v <> vs, n))) -> L.Is(G.bounded(vs, n)):
  match v:
    case G.Null{}:
      e
    case G.Prim{c}:
      e
    case G.Ref{+i}:
      L.both_r(G.lt(i, n), G.bounded(vs, n), e)

def pick_bounded(vs: P.Vals(), i: Nat, +n: Nat, +b: L.Is(G.bounded(vs, n))) -> L.Is(G.bounded([G.pick(vs, i)], n)):
  match vs i:
    case Nil{} i:
      {==}
    case Con{+v, +t} 0n:
      bounded_head(v, t, n, b)
    case Con{+v, +t} 1n+p:
      pick_bounded(t, p, n, bounded_tail(v, t, n, b))

def locals_bounded(xs: L.Nats(), +env: P.Vals(), +n: Nat, +b: L.Is(G.bounded(env, n)))
  -> L.Is(G.bounded(P.locals(xs, env), n)):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      bounded_cons(G.pick(env, x), P.locals(t, env), n, pick_bounded(env, x, n, b), locals_bounded(t, env, n, b))

def change_bounded(vs: P.Vals(), i: Nat, +w: G.Value, +n: Nat, +b: L.Is(G.bounded(vs, n)), +e: L.Is(G.bounded([w], n)))
  -> L.Is(G.bounded(P.change(vs, i, w), n)):
  match vs i:
    case Nil{} i:
      {==}
    case Con{+v, +t} 0n:
      bounded_cons(w, t, n, e, bounded_tail(v, t, n, b))
    case Con{+v, +t} 1n+p:
      +q = p
      bounded_cons(v, P.change(t, q, w), n, bounded_head(v, t, n, b),
        change_bounded(t, q, w, n, bounded_tail(v, t, n, b), e))

def overwrite_bounded(vs: P.Vals(), data: L.Nats(), +n: Nat, +b: L.Is(G.bounded(vs, n)))
  -> L.Is(G.bounded(P.overwrite(vs, data), n)):
  match vs data:
    case Nil{} data:
      {==}
    case Con{+v, +t} Nil{}:
      b
    case Con{+v, +t} Con{d, dt}:
      overwrite_bounded(t, dt, n, bounded_tail(v, t, n, b))

def store_size(ns: P.Heap(), i: Nat, -vs: P.Vals()) -> {G.size(G.Node, P.store(ns, i, vs)) == G.size(G.Node, ns) : Nat}:
  match ns i:
    case Nil{} i:
      {==}
    case Con{G.Node{l, old}, t} 0n:
      {==}
    case Con{n, +t} 1n+p:
      +q = p
      Equal.cong(Nat, Nat, x => 1n+x, G.size(G.Node, P.store(t, q, vs)), G.size(G.Node, t), store_size(t, q, vs))

def store_bounded(ns: P.Heap(), i: Nat, +vs: P.Vals(), +n: Nat, +b: L.Is(G.bounded_nodes(ns, n)),
    +e: L.Is(G.bounded(vs, n))) -> L.Is(G.bounded_nodes(P.store(ns, i, vs), n)):
  match ns i:
    case Nil{} i:
      {==}
    case Con{G.Node{l, +old}, +t} 0n:
      L.both_i(G.bounded(vs, n), G.bounded_nodes(t, n), e, L.both_r(G.bounded(old, n), G.bounded_nodes(t, n), b))
    case Con{G.Node{l, +old}, +t} 1n+p:
      +q = p
      L.both_i(G.bounded(old, n), G.bounded_nodes(P.store(t, q, vs), n),
        L.both_l(G.bounded(old, n), G.bounded_nodes(t, n), b),
        store_bounded(t, q, vs, n, L.both_r(G.bounded(old, n), G.bounded_nodes(t, n), b), e))

def append_bounded(ns: P.Heap(), +l: Nat, +vs: P.Vals(), +n: Nat, +b: L.Is(G.bounded_nodes(ns, n)),
    +e: L.Is(G.bounded(vs, n))) -> L.Is(G.bounded_nodes(G.join(G.Node, ns, [G.Node{l, vs}]), n)):
  match ns:
    case Nil{}:
      L.both_i(G.bounded(vs, n), True{}, e, {==})
    case Con{G.Node{k, +ws}, +t}:
      L.both_i(G.bounded(ws, n), G.bounded_nodes(G.join(G.Node, t, [G.Node{l, vs}]), n),
        L.both_l(G.bounded(ws, n), G.bounded_nodes(t, n), b),
        append_bounded(t, l, vs, n, L.both_r(G.bounded(ws, n), G.bounded_nodes(t, n), b), e))

def append_size(ns: P.Heap(), -x: G.Node) -> {G.size(G.Node, G.join(G.Node, ns, [x])) == 1n+G.size(G.Node, ns) : Nat}:
  match ns:
    case Nil{}:
      {==}
    case Con{n, +t}:
      Equal.cong(Nat, Nat, y => 1n+y, G.size(G.Node, G.join(G.Node, t, [x])), 1n+G.size(G.Node, t), append_size(t, x))

# Outcomes
# --------

def out(r: P.Res) -> P.Out:
  match r:
    case P.Res{o, h, s, xs}:
      o

def heap(r: P.Res) -> P.Heap():
  match r:
    case P.Res{o, h, s, xs}:
      h

def out_bounded(o: P.Out, +n: Nat) -> Bool:
  match o:
    case P.Returned{v}:
      G.bounded([v], n)
    case P.Threw{v}:
      G.bounded([v], n)
    case P.Unfinished{}:
      True{}
    case P.Strayed{}:
      True{}

# After a run that started with n objects: no object is gone, and the outcome
# and all objects refer only to objects that exist.
type Sane<-n: Nat, -o: P.Out, -h: List<&2, G.Node>> is Data:
  Sane{
    more: {G.lt(n, 1n+G.size(G.Node, h)) == True{} : Bool},
    value: {out_bounded(o, G.size(G.Node, h)) == True{} : Bool},
    held: {G.bounded_nodes(h, G.size(G.Node, h)) == True{} : Bool}}

def SaneRes(n: Nat, r: P.Res) -> Data:
  Sane<n, out(r), heap(r)>

def SaneAct(n: Nat, a: P.Act) -> Data:
  match a:
    case P.Act{o, h}:
      Sane<n, o, h>

def wf_i(+env: P.Vals(), +h: P.Heap(), a: L.Is(G.bounded(env, G.size(G.Node, h))),
    b: L.Is(G.bounded_nodes(h, G.size(G.Node, h)))) -> L.Is(G.well_formed(G.Graph{h, env})):
  L.both_i(G.bounded(env, G.size(G.Node, h)), G.bounded_nodes(h, G.size(G.Node, h)), a, b)

def wf_env(+env: P.Vals(), +h: P.Heap(), w: L.Is(G.well_formed(G.Graph{h, env}))) -> L.Is(G.bounded(env, G.size(G.Node, h))):
  L.both_l(G.bounded(env, G.size(G.Node, h)), G.bounded_nodes(h, G.size(G.Node, h)), w)

def wf_heap(+env: P.Vals(), +h: P.Heap(), w: L.Is(G.well_formed(G.Graph{h, env})))
  -> L.Is(G.bounded_nodes(h, G.size(G.Node, h))):
  L.both_r(G.bounded(env, G.size(G.Node, h)), G.bounded_nodes(h, G.size(G.Node, h)), w)

def unchanged(+o: P.Out, +h: P.Heap(), v: L.Is(out_bounded(o, G.size(G.Node, h))),
    b: L.Is(G.bounded_nodes(h, G.size(G.Node, h)))) -> Sane<G.size(G.Node, h), o, h>:
  Sane{le_refl(G.size(G.Node, h)), v, b}

def stored(+o: P.Out, +h: P.Heap(), +i: Nat, +vs: P.Vals(), v: L.Is(out_bounded(o, G.size(G.Node, h))),
    b: L.Is(G.bounded_nodes(h, G.size(G.Node, h))), e: L.Is(G.bounded(vs, G.size(G.Node, h))))
  -> Sane<G.size(G.Node, h), o, P.store(h, i, vs)>:
  +q = Equal.sym(Nat, G.size(G.Node, P.store(h, i, vs)), G.size(G.Node, h), store_size(h, i, vs))
  Sane{
    (%q : L.Is(G.lt(G.size(G.Node, h), 1n+_))
    le_refl(G.size(G.Node, h))),
    (%q : L.Is(out_bounded(o, _))
    v),
    (%q : L.Is(G.bounded_nodes(P.store(h, i, vs), _))
    store_bounded(h, i, vs, G.size(G.Node, h), b, e))}

def plus_bounded(v: G.Value, w: G.Value, -n: Nat) -> L.Is(out_bounded(P.plus(v, w), n)):
  match v w:
    case G.Null{} w:
      {==}
    case G.Prim{c} G.Null{}:
      {==}
    case G.Prim{c} G.Prim{d}:
      {==}
    case G.Prim{c} G.Ref{j}:
      {==}
    case G.Ref{i} w:
      {==}

def bit_bounded(b: Bool, -n: Nat) -> L.Is(G.bounded([P.bit(b)], n)):
  match b:
    case False{}:
      {==}
    case True{}:
      {==}

def get_bounded(v: G.Value, +h: P.Heap(), +i: Nat, +n: Nat, +b: L.Is(G.bounded_nodes(h, n)))
  -> L.Is(out_bounded(P.get(v, h, i), n)):
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      {==}
    case G.Ref{+k}:
      pick_bounded(G.held(G.find(h, k)), i, n, V.held_bounded(h, k, n, b))

def put_sane(v: G.Value, +h: P.Heap(), +i: Nat, +w: G.Value, +b: L.Is(G.bounded_nodes(h, G.size(G.Node, h))),
    +e: L.Is(G.bounded([w], G.size(G.Node, h)))) -> SaneAct(G.size(G.Node, h), P.put(v, h, i, w)):
  match v:
    case G.Null{}:
      unchanged(P.Threw{G.Prim{0n}}, h, {==}, b)
    case G.Prim{c}:
      unchanged(P.Threw{G.Prim{0n}}, h, {==}, b)
    case G.Ref{+k}:
      stored(P.Returned{w}, h, k, P.change(G.held(G.find(h, k)), i, w), e, b,
        change_bounded(G.held(G.find(h, k)), i, w, G.size(G.Node, h), V.held_bounded(h, k, G.size(G.Node, h), b), e))

def new_sane(+l: Nat, +vs: P.Vals(), +h: P.Heap(), +b: L.Is(G.bounded_nodes(h, G.size(G.Node, h))),
    +e: L.Is(G.bounded(vs, G.size(G.Node, h))))
  -> Sane<G.size(G.Node, h), P.Returned{G.Ref{G.size(G.Node, h)}}, G.join(G.Node, h, [G.Node{l, vs}])>:
  +n = G.size(G.Node, h)
  +q = Equal.sym(Nat, G.size(G.Node, G.join(G.Node, h, [G.Node{l, vs}])), 1n+n, append_size(h, G.Node{l, vs}))
  +m = le_more(n)
  Sane{
    (%q : L.Is(G.lt(n, 1n+_))
    m),
    (%q : L.Is(G.both(G.lt(n, _), True{}))
    L.both_i(G.lt(n, 1n+n), True{}, le_refl(n), {==})),
    (%q : L.Is(G.bounded_nodes(G.join(G.Node, h, [G.Node{l, vs}]), _))
    append_bounded(h, l, vs, 1n+n, bounded_nodes_more(h, n, 1n+n, b, m), bounded_more(vs, n, 1n+n, e, m)))}

def act_sane(s: P.Step, +env: P.Vals(), +h: P.Heap(), +w: L.Is(G.well_formed(G.Graph{h, env})))
  -> SaneAct(G.size(G.Node, h), P.act(s, env, h)):
  match s:
    case P.Local{+x}:
      unchanged(P.Returned{G.pick(env, x)}, h, pick_bounded(env, x, G.size(G.Node, h), wf_env(env, h, w)), wf_heap(env, h, w))
    case P.Number{+n}:
      unchanged(P.Returned{G.Prim{n}}, h, {==}, wf_heap(env, h, w))
    case P.Nothing{}:
      unchanged(P.Returned{G.Null{}}, h, {==}, wf_heap(env, h, w))
    case P.Same{+x, +y}:
      unchanged(P.Returned{P.bit(G.identical(G.pick(env, x), G.pick(env, y)))}, h,
        bit_bounded(G.identical(G.pick(env, x), G.pick(env, y)), G.size(G.Node, h)), wf_heap(env, h, w))
    case P.Plus{+x, +y}:
      unchanged(P.plus(G.pick(env, x), G.pick(env, y)), h,
        plus_bounded(G.pick(env, x), G.pick(env, y), G.size(G.Node, h)), wf_heap(env, h, w))
    case P.New{+l, +xs}:
      new_sane(l, P.locals(xs, env), h, wf_heap(env, h, w), locals_bounded(xs, env, G.size(G.Node, h), wf_env(env, h, w)))
    case P.Get{+x, +i}:
      unchanged(P.get(G.pick(env, x), h, i), h,
        get_bounded(G.pick(env, x), h, i, G.size(G.Node, h), wf_heap(env, h, w)), wf_heap(env, h, w))
    case P.Put{+x, +i, +y}:
      put_sane(G.pick(env, x), h, i, G.pick(env, y), wf_heap(env, h, w),
        pick_bounded(env, y, G.size(G.Node, h), wf_env(env, h, w)))
    case P.Throw{+x}:
      unchanged(P.Threw{G.pick(env, x)}, h, pick_bounded(env, x, G.size(G.Node, h), wf_env(env, h, w)), wf_heap(env, h, w))

def done_sane(a: P.Act, -n: Nat, -s: P.Source, e: SaneAct(n, a)) -> SaneRes(n, P.done(a, s)):
  match a:
    case P.Act{o, h}:
      e

def said_bounded(ok: Bool, -c: Nat, -n: Nat) -> L.Is(out_bounded(P.said(ok, c), n)):
  match ok:
    case False{}:
      {==}
    case True{}:
      {==}

def fill_sane(v: G.Value, +o: P.Out, +h: P.Heap(), +d: L.Nats(), +b: L.Is(G.bounded_nodes(h, G.size(G.Node, h))),
    +e: L.Is(out_bounded(o, G.size(G.Node, h)))) -> Sane<G.size(G.Node, h), o, P.fill(v, h, d)>:
  match v:
    case G.Null{}:
      unchanged(o, h, e, b)
    case G.Prim{c}:
      unchanged(o, h, e, b)
    case G.Ref{+k}:
      stored(o, h, k, P.overwrite(G.held(G.find(h, k)), d), e, b,
        overwrite_bounded(G.held(G.find(h, k)), d, G.size(G.Node, h), V.held_bounded(h, k, G.size(G.Node, h), b)))

def answered_sane(a: P.Answer, +h: P.Heap(), v: G.Value, -op: Nat, -sent: G.Graph,
    +b: L.Is(G.bounded_nodes(h, G.size(G.Node, h)))) -> SaneRes(G.size(G.Node, h), P.answered(a, h, v, op, sent)):
  match a:
    case P.NoAnswer{}:
      unchanged(P.Strayed{}, h, {==}, b)
    case P.Answer{P.Reply{+ok, +c, +d}, s}:
      fill_sane(v, P.said(ok, c), h, d, b, said_bounded(ok, c, G.size(G.Node, h)))

def prefix_sane(-xs: R.Xs(), +n: Nat, +m: Nat, r: P.Res, +e: L.Is(G.lt(n, 1n+m)), s: SaneRes(m, r))
  -> SaneRes(n, P.prefix(xs, r)):
  match r s:
    case P.Res{o, +h, s, ys} Sane{+a, b, c}:
      Sane{le_trans(n, m, G.size(G.Node, h), e, a), b, c}

# The state in which a second part starts.
def SaneNext(+env: P.Vals(), j: R.Next()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @w: L.Is(G.well_formed(G.Graph{h, v <> env}))
    -> SaneRes(G.size(G.Node, h), j(v, h, s))

def second_wf(+n: Nat, +env: P.Vals(), +v: G.Value, +h: P.Heap(), +a: L.Is(G.lt(n, 1n+G.size(G.Node, h))),
    +b: L.Is(G.bounded([v], G.size(G.Node, h))), +c: L.Is(G.bounded_nodes(h, G.size(G.Node, h))),
    +e: L.Is(G.bounded(env, n))) -> L.Is(G.well_formed(G.Graph{h, v <> env})):
  wf_i(v <> env, h, bounded_cons(v, env, G.size(G.Node, h), b, bounded_more(env, n, G.size(G.Node, h), e, a)), c)

def next_sane(+n: Nat, +env: P.Vals(), r: P.Res, j: R.Next(), +e: L.Is(G.bounded(env, n)), s: SaneRes(n, r),
    k: SaneNext(env, j)) -> SaneRes(n, P.next(r, j)):
  match r s:
    case P.Res{P.Returned{+v}, +h, +q, +xs} Sane{+a, +b, +c}:
      prefix_sane(xs, n, G.size(G.Node, h), j(v, h, q), a, k(v, h, q, second_wf(n, env, v, h, a, b, c, e)))
    case P.Res{P.Threw{v}, h, q, xs} s:
      s
    case P.Res{P.Unfinished{}, h, q, xs} s:
      s
    case P.Res{P.Strayed{}, h, q, xs} s:
      s

def rescue_sane(+n: Nat, +env: P.Vals(), r: P.Res, j: R.Next(), +e: L.Is(G.bounded(env, n)), s: SaneRes(n, r),
    k: SaneNext(env, j)) -> SaneRes(n, P.rescue(r, j)):
  match r s:
    case P.Res{P.Returned{v}, h, q, xs} s:
      s
    case P.Res{P.Threw{+v}, +h, +q, +xs} Sane{+a, +b, +c}:
      prefix_sane(xs, n, G.size(G.Node, h), j(v, h, q), a, k(v, h, q, second_wf(n, env, v, h, a, b, c, e)))
    case P.Res{P.Unfinished{}, h, q, xs} s:
      s
    case P.Res{P.Strayed{}, h, q, xs} s:
      s

def call_wf(+xs: L.Nats(), +env: P.Vals(), +h: P.Heap(), +w: L.Is(G.well_formed(G.Graph{h, env})))
  -> L.Is(G.well_formed(G.Graph{h, P.locals(xs, env)})):
  wf_i(P.locals(xs, env), h, locals_bounded(xs, env, G.size(G.Node, h), wf_env(env, h, w)), wf_heap(env, h, w))

def sane(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source,
    +w: L.Is(G.well_formed(G.Graph{h, env}))) -> SaneRes(G.size(G.Node, h), P.run(fuel, code, p, env, h, s)):
  match fuel code:
    case 0n code:
      unchanged(P.Unfinished{}, h, {==}, wf_heap(env, h, w))
    case 1n+f P.Do{+d}:
      done_sane(P.act(d, env, h), G.size(G.Node, h), s, act_sane(d, env, h, w))
    case 1n+f P.Let{+a, +b}:
      +g = f
      next_sane(G.size(G.Node, h), env, P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        wf_env(env, h, w), sane(g, a, p, env, h, s, w),
        +v => +h2 => +s2 => w2 => sane(g, b, p, v <> env, h2, s2, w2))
    case 1n+f P.If{+x, +a, +b}:
      sane(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s, w)
    case 1n+f P.Call{+m, +xs}:
      sane(f, P.body(p, m), p, P.locals(xs, env), h, s, call_wf(xs, env, h, w))
    case 1n+f P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      answered_sane(P.ask(s, op, sent), h, v, op, sent, wf_heap(env, h, w))
    case 1n+f P.Try{+a, +b}:
      +g = f
      rescue_sane(G.size(G.Node, h), env, P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        wf_env(env, h, w), sane(g, a, p, env, h, s, w),
        +v => +h2 => +s2 => w2 => sane(g, b, p, v <> env, h2, s2, w2))
