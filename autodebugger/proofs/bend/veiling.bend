import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C
import ./observing.bend as O
import ./program.bend as P
import ./recording.bend as R
import ./moving.bend as W
import ./staying.bend as S
import ./stripping.bend as K
import ./watching.bend as A

# A program under watch cannot notice what a snapshot lacks: from two states
# with the same snapshot it takes the same path, to states with the same
# snapshot. "Veiled" is a heap seen without what unsaved objects hold.

# Which objects are unsaved can be seen in the snapshot.
# ------------------------------------------------------

def zero_same(k: Nat, l: Nat, e: L.Is(G.eq(k, l))) -> {A.is_zero(k) == A.is_zero(l) : Bool}:
  match k l:
    case 0n 0n:
      {==}
    case 0n 1n+q:
      L.clash({True{} == False{} : Bool}, e)
    case 1n+p 0n:
      L.clash({False{} == True{} : Bool}, e)
    case 1n+p 1n+q:
      {==}

def unsaved_same(+m: C.Links(), a: K.Found(), b: K.Found(), +e: L.Is(G.same_node(m, K.strip_found(a), K.strip_found(b))))
  -> {A.is_unsaved(a) == A.is_unsaved(b) : Bool}:
  match a b:
    case None{} b:
      L.clash({False{} == A.is_unsaved(b) : Bool}, e)
    case Some{G.Node{0n, vs}} None{}:
      L.clash({True{} == False{} : Bool}, e)
    case Some{G.Node{1n+k, vs}} None{}:
      {==}
    case Some{G.Node{0n, vs}} Some{G.Node{0n, ws}}:
      {==}
    case Some{G.Node{0n, vs}} Some{G.Node{1n+l, ws}}:
      L.clash({True{} == False{} : Bool}, e)
    case Some{G.Node{1n+k, vs}} Some{G.Node{0n, ws}}:
      L.clash({False{} == True{} : Bool}, e)
    case Some{G.Node{1n+k, vs}} Some{G.Node{1n+l, ws}}:
      {==}

def veiled_node(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +a: Nat, +b: Nat, +e: L.Is(W.near(m, P.strip(h), P.strip(k))),
    l: L.Is(G.linked(m, a, b))) -> L.Is(G.same_node(m, K.strip_found(G.find(h, a)), K.strip_found(G.find(k, b)))):
  %K.find_strip(h, a) : L.Is(G.same_node(m, _, K.strip_found(G.find(k, b))))
  %K.find_strip(k, b) : L.Is(G.same_node(m, G.find(P.strip(h), a), _))
  C.linked_node(m, m, P.strip(h), P.strip(k), a, b, W.near_nodes(m, P.strip(h), P.strip(k), e), l)

def sealed_same(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +e: L.Is(W.near(m, P.strip(h), P.strip(k))), v: G.Value, w: G.Value,
    f: L.Is(G.same_value(m, v, w))) -> {A.sealed(v, h) == A.sealed(w, k) : Bool}:
  O.matched(m, v, w, a => b => {A.sealed(a, h) == A.sealed(b, k) : Bool}, f, {==}, +c => {==},
    +a => +b => l => unsaved_same(m, G.find(h, a), G.find(k, b), veiled_node(m, h, k, a, b, e, l)))

def touches_same(d: P.Step, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(), +k: P.Heap(),
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_values(m, env, fnv)))
  -> {A.touches(d, env, h) == A.touches(d, fnv, k) : Bool}:
  match d:
    case P.Local{x}:
      {==}
    case P.Number{n}:
      {==}
    case P.Nothing{}:
      {==}
    case P.Same{x, y}:
      {==}
    case P.Plus{x, y}:
      {==}
    case P.New{l, xs}:
      {==}
    case P.Get{+x, i}:
      sealed_same(m, h, k, e, G.pick(env, x), G.pick(fnv, x), O.pick_same(m, env, fnv, x, f))
    case P.Put{+x, i, y}:
      sealed_same(m, h, k, e, G.pick(env, x), G.pick(fnv, x), O.pick_same(m, env, fnv, x, f))
    case P.Throw{x}:
      {==}

# Steps on a veiled heap
# ----------------------

# Writing vs over what node n holds looks, veiled, like writing ws.
def Writes(n: K.Found(), vs: P.Vals(), ws: P.Vals()) -> Data:
  match n:
    case None{}:
      Unit
    case Some{G.Node{0n, old}}:
      {ws == Nil{} : P.Vals()}
    case Some{G.Node{1n+l, old}}:
      {vs == ws : P.Vals()}

def store_strip(h: P.Heap(), i: Nat, +vs: P.Vals(), +ws: P.Vals(), r: Writes(G.find(h, i), vs, ws))
  -> {P.strip(P.store(h, i, vs)) == P.store(P.strip(h), i, ws) : P.Heap()}:
  match h i:
    case Nil{} i:
      {==}
    case Con{G.Node{0n, old}, +t} 0n:
      %Equal.sym(P.Vals(), ws, Nil{}, r) : {G.Node{0n, Nil{}} <> P.strip(t) == G.Node{0n, _} <> P.strip(t) : P.Heap()}
      {==}
    case Con{G.Node{1n+l, old}, +t} 0n:
      +k = l
      %r : {G.Node{1n+k, vs} <> P.strip(t) == G.Node{1n+k, _} <> P.strip(t) : P.Heap()}
      {==}
    case Con{+n, +t} 1n+p:
      +q = p
      L.cons(G.Node, P.strip_node(n), P.strip(P.store(t, q, vs)), P.store(P.strip(t), q, ws), store_strip(t, q, vs, ws, r))

def change_writes(n: K.Found(), -j: Nat, -w: G.Value)
  -> Writes(n, P.change(G.held(n), j, w), P.change(G.held(K.strip_found(n)), j, w)):
  match n:
    case None{}:
      Unit{}
    case Some{G.Node{0n, old}}:
      {==}
    case Some{G.Node{1n+l, old}}:
      {==}

def overwrite_writes(n: K.Found(), -d: L.Nats())
  -> Writes(n, P.overwrite(G.held(n), d), P.overwrite(G.held(K.strip_found(n)), d)):
  match n:
    case None{}:
      Unit{}
    case Some{G.Node{0n, old}}:
      {==}
    case Some{G.Node{1n+l, old}}:
      {==}

def join_strip(h: P.Heap(), -n: G.Node) -> {P.strip(G.join(G.Node, h, [n])) == G.join(G.Node, P.strip(h), [P.strip_node(n)]) : P.Heap()}:
  match h:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.cons(G.Node, P.strip_node(x), P.strip(G.join(G.Node, t, [n])), G.join(G.Node, P.strip(t), [P.strip_node(n)]), join_strip(t, n))

def open_held(n: K.Found(), e: L.Not(A.is_unsaved(n))) -> {G.held(K.strip_found(n)) == G.held(n) : P.Vals()}:
  match n:
    case None{}:
      {==}
    case Some{G.Node{0n, vs}}:
      L.clash2({Nil{} == vs : P.Vals()}, e)
    case Some{G.Node{1n+l, vs}}:
      {==}

def get_strip(v: G.Value, +h: P.Heap(), +i: Nat, e: L.Not(A.sealed(v, h))) -> {P.get(v, P.strip(h), i) == P.get(v, h, i) : P.Out}:
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      {==}
    case G.Ref{+n}:
      %Equal.sym(K.Found(), G.find(P.strip(h), n), K.strip_found(G.find(h, n)), K.find_strip(h, n))
        : {P.Returned{G.pick(G.held(_), i)} == P.Returned{G.pick(G.held(G.find(h, n)), i)} : P.Out}
      Equal.cong(P.Vals(), P.Out, x => P.Returned{G.pick(x, i)}, G.held(K.strip_found(G.find(h, n))), G.held(G.find(h, n)),
        open_held(G.find(h, n), e))

def veiled_act(a: P.Act) -> P.Act:
  match a:
    case P.Act{o, h}:
      P.Act{o, P.strip(h)}

def veiled_res(r: P.Res) -> P.Res:
  match r:
    case P.Res{o, h, s, xs}:
      P.Res{o, P.strip(h), s, xs}

def put_strip(v: G.Value, +h: P.Heap(), +i: Nat, +w: G.Value) -> {P.put(v, P.strip(h), i, w) == veiled_act(P.put(v, h, i, w)) : P.Act}:
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      {==}
    case G.Ref{+n}:
      %Equal.sym(K.Found(), G.find(P.strip(h), n), K.strip_found(G.find(h, n)), K.find_strip(h, n))
        : {P.Act{P.Returned{w}, P.store(P.strip(h), n, P.change(G.held(_), i, w))}
            == P.Act{P.Returned{w}, P.strip(P.store(h, n, P.change(G.held(G.find(h, n)), i, w)))} : P.Act}
      Equal.cong(P.Heap(), P.Act, x => P.Act{P.Returned{w}, x}, P.store(P.strip(h), n, P.change(G.held(K.strip_found(G.find(h, n))), i, w)),
        P.strip(P.store(h, n, P.change(G.held(G.find(h, n)), i, w))),
        Equal.sym(P.Heap(), P.strip(P.store(h, n, P.change(G.held(G.find(h, n)), i, w))),
          P.store(P.strip(h), n, P.change(G.held(K.strip_found(G.find(h, n))), i, w)),
          store_strip(h, n, P.change(G.held(G.find(h, n)), i, w), P.change(G.held(K.strip_found(G.find(h, n))), i, w),
            change_writes(G.find(h, n), i, w))))

def fill_strip(v: G.Value, +h: P.Heap(), +d: L.Nats()) -> {P.fill(v, P.strip(h), d) == P.strip(P.fill(v, h, d)) : P.Heap()}:
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      {==}
    case G.Ref{+n}:
      %Equal.sym(K.Found(), G.find(P.strip(h), n), K.strip_found(G.find(h, n)), K.find_strip(h, n))
        : {P.store(P.strip(h), n, P.overwrite(G.held(_), d)) == P.strip(P.store(h, n, P.overwrite(G.held(G.find(h, n)), d))) : P.Heap()}
      Equal.sym(P.Heap(), P.strip(P.store(h, n, P.overwrite(G.held(G.find(h, n)), d))),
        P.store(P.strip(h), n, P.overwrite(G.held(K.strip_found(G.find(h, n))), d)),
        store_strip(h, n, P.overwrite(G.held(G.find(h, n)), d), P.overwrite(G.held(K.strip_found(G.find(h, n))), d),
          overwrite_writes(G.find(h, n), d)))

# A match of the veiled results is a veiled match of the results.
def lift(-m: C.Links(), r: P.Res, q: P.Res, s: W.Sim<False{}, m, veiled_res(r), veiled_res(q)>) -> W.Sim<True{}, m, r, q>:
  match r q s:
    case P.Res{o, h, a, xs} P.Res{u, k, b, ys} W.Sim{pre, heaps, outs, srcs, logs}:
      W.Sim{pre, heaps, outs, srcs, logs}

def done_veiled(a: P.Act, -s: P.Source) -> {P.done(veiled_act(a), s) == veiled_res(P.done(a, s)) : P.Res}:
  match a:
    case P.Act{o, h}:
      {==}

def lift_act(+m: C.Links(), +a: P.Act, +b: P.Act, +s: P.Source, x: W.SimAct(m, veiled_act(a), veiled_act(b), s))
  -> W.Sim<True{}, m, P.done(a, s), P.done(b, s)>:
  lift(m, P.done(a, s), P.done(b, s),
    (%done_veiled(a, s) : W.Sim<False{}, m, _, veiled_res(P.done(b, s))>
    %done_veiled(b, s) : W.Sim<False{}, m, P.done(veiled_act(a), s), _>
    x))

# An object that this very step creates and that cannot be saved.
def new_sealed(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +vs: P.Vals(), +ws: P.Vals(), +s: P.Source,
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))))
  -> W.Sim<True{}, m, P.Res{P.Returned{G.Ref{G.size(G.Node, h)}}, G.join(G.Node, h, [G.Node{0n, vs}]), s, Nil{}},
      P.Res{P.Returned{G.Ref{G.size(G.Node, k)}}, G.join(G.Node, k, [G.Node{0n, ws}]), s, Nil{}}>:
  +a = G.size(G.Node, h)
  +b = G.size(G.Node, k)
  W.Sim{[G.Link{a, b}],
    (%Equal.sym(P.Heap(), P.strip(G.join(G.Node, h, [G.Node{0n, vs}])), G.join(G.Node, P.strip(h), [G.Node{0n, Nil{}}]), join_strip(h, G.Node{0n, vs}))
      : L.Is(W.near(G.Link{a, b} <> m, _, P.strip(G.join(G.Node, k, [G.Node{0n, ws}]))))
    %Equal.sym(P.Heap(), P.strip(G.join(G.Node, k, [G.Node{0n, ws}])), G.join(G.Node, P.strip(k), [G.Node{0n, Nil{}}]), join_strip(k, G.Node{0n, ws}))
      : L.Is(W.near(G.Link{a, b} <> m, G.join(G.Node, P.strip(h), [G.Node{0n, Nil{}}]), _))
    %K.size_strip(h) : L.Is(W.near(G.Link{_, b} <> m, G.join(G.Node, P.strip(h), [G.Node{0n, Nil{}}]), G.join(G.Node, P.strip(k), [G.Node{0n, Nil{}}])))
    %K.size_strip(k) : L.Is(W.near(G.Link{G.size(G.Node, P.strip(h)), _} <> m, G.join(G.Node, P.strip(h), [G.Node{0n, Nil{}}]), G.join(G.Node, P.strip(k), [G.Node{0n, Nil{}}])))
    W.new_near(m, P.strip(h), P.strip(k), 0n, Nil{}, Nil{}, e, {==})),
    L.either_il(G.both(G.eq(a, a), G.eq(b, b)), G.linked(m, a, b), L.both_i(G.eq(a, a), G.eq(b, b), L.eq_refl(a), L.eq_refl(b))),
    {==}, {==}}

def new_saved(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +l: Nat, +vs: P.Vals(), +ws: P.Vals(), +s: P.Source,
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_values(m, vs, ws)))
  -> W.Sim<True{}, m, P.Res{P.Returned{G.Ref{G.size(G.Node, h)}}, G.join(G.Node, h, [G.Node{1n+l, vs}]), s, Nil{}},
      P.Res{P.Returned{G.Ref{G.size(G.Node, k)}}, G.join(G.Node, k, [G.Node{1n+l, ws}]), s, Nil{}}>:
  +a = G.size(G.Node, h)
  +b = G.size(G.Node, k)
  W.Sim{[G.Link{a, b}],
    (%Equal.sym(P.Heap(), P.strip(G.join(G.Node, h, [G.Node{1n+l, vs}])), G.join(G.Node, P.strip(h), [G.Node{1n+l, vs}]), join_strip(h, G.Node{1n+l, vs}))
      : L.Is(W.near(G.Link{a, b} <> m, _, P.strip(G.join(G.Node, k, [G.Node{1n+l, ws}]))))
    %Equal.sym(P.Heap(), P.strip(G.join(G.Node, k, [G.Node{1n+l, ws}])), G.join(G.Node, P.strip(k), [G.Node{1n+l, ws}]), join_strip(k, G.Node{1n+l, ws}))
      : L.Is(W.near(G.Link{a, b} <> m, G.join(G.Node, P.strip(h), [G.Node{1n+l, vs}]), _))
    %K.size_strip(h) : L.Is(W.near(G.Link{_, b} <> m, G.join(G.Node, P.strip(h), [G.Node{1n+l, vs}]), G.join(G.Node, P.strip(k), [G.Node{1n+l, ws}])))
    %K.size_strip(k) : L.Is(W.near(G.Link{G.size(G.Node, P.strip(h)), _} <> m, G.join(G.Node, P.strip(h), [G.Node{1n+l, vs}]), G.join(G.Node, P.strip(k), [G.Node{1n+l, ws}])))
    W.new_near(m, P.strip(h), P.strip(k), 1n+l, vs, ws, e, f)),
    L.either_il(G.both(G.eq(a, a), G.eq(b, b)), G.linked(m, a, b), L.both_i(G.eq(a, a), G.eq(b, b), L.eq_refl(a), L.eq_refl(b))),
    {==}, {==}}

def act_veiled(d: P.Step, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(), +k: P.Heap(), +s: P.Source,
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_values(m, env, fnv)),
    +uh: L.Not(A.touches(d, env, h)), +uk: L.Not(A.touches(d, fnv, k)))
  -> W.Sim<True{}, m, P.done(P.act(d, env, h), s), P.done(P.act(d, fnv, k), s)>:
  match d:
    case P.Local{+x}:
      lift_act(m, P.act(P.Local{x}, env, h), P.act(P.Local{x}, fnv, k), s, W.act_same(P.Local{x}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))
    case P.Number{+n}:
      lift_act(m, P.act(P.Number{n}, env, h), P.act(P.Number{n}, fnv, k), s, W.act_same(P.Number{n}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))
    case P.Nothing{}:
      lift_act(m, P.act(P.Nothing{}, env, h), P.act(P.Nothing{}, fnv, k), s, W.act_same(P.Nothing{}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))
    case P.Same{+x, +y}:
      lift_act(m, P.act(P.Same{x, y}, env, h), P.act(P.Same{x, y}, fnv, k), s, W.act_same(P.Same{x, y}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))
    case P.Plus{+x, +y}:
      lift_act(m, P.act(P.Plus{x, y}, env, h), P.act(P.Plus{x, y}, fnv, k), s, W.act_same(P.Plus{x, y}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))
    case P.New{0n, +xs}:
      new_sealed(m, h, k, P.locals(xs, env), P.locals(xs, fnv), s, e)
    case P.New{1n+l, +xs}:
      new_saved(m, h, k, l, P.locals(xs, env), P.locals(xs, fnv), s, e, W.locals_same(xs, m, env, fnv, f))
    case P.Get{+x, +i}:
      lift_act(m, P.act(P.Get{x, i}, env, h), P.act(P.Get{x, i}, fnv, k), s,
        (%get_strip(G.pick(env, x), h, i, uh) : W.SimAct(m, P.Act{_, P.strip(h)}, P.Act{P.get(G.pick(fnv, x), k, i), P.strip(k)}, s)
        %get_strip(G.pick(fnv, x), k, i, uk) : W.SimAct(m, P.Act{P.get(G.pick(env, x), P.strip(h), i), P.strip(h)}, P.Act{_, P.strip(k)}, s)
        W.act_same(P.Get{x, i}, m, env, fnv, P.strip(h), P.strip(k), s, e, f)))
    case P.Put{+x, +i, +y}:
      lift_act(m, P.act(P.Put{x, i, y}, env, h), P.act(P.Put{x, i, y}, fnv, k), s,
        (%put_strip(G.pick(env, x), h, i, G.pick(env, y)) : W.SimAct(m, _, veiled_act(P.put(G.pick(fnv, x), k, i, G.pick(fnv, y))), s)
        %put_strip(G.pick(fnv, x), k, i, G.pick(fnv, y)) : W.SimAct(m, P.put(G.pick(env, x), P.strip(h), i, G.pick(env, y)), _, s)
        W.act_same(P.Put{x, i, y}, m, env, fnv, P.strip(h), P.strip(k), s, e, f)))
    case P.Throw{+x}:
      lift_act(m, P.act(P.Throw{x}, env, h), P.act(P.Throw{x}, fnv, k), s, W.act_same(P.Throw{x}, m, env, fnv, P.strip(h), P.strip(k), s, e, f))

def answered_veiled(a: P.Answer, +h: P.Heap(), +v: G.Value, -op: Nat, -sent: G.Graph)
  -> {P.answered(a, P.strip(h), v, op, sent) == veiled_res(P.answered(a, h, v, op, sent)) : P.Res}:
  match a:
    case P.NoAnswer{}:
      {==}
    case P.Answer{P.Reply{+ok, +c, +d}, +s}:
      %fill_strip(v, h, d)
        : {P.Res{P.said(ok, c), P.fill(v, P.strip(h), d), s, [P.Crossing{op, sent, P.Reply{ok, c, d}}]}
            == P.Res{P.said(ok, c), _, s, [P.Crossing{op, sent, P.Reply{ok, c, d}}]} : P.Res}
      {==}

# Whole runs under watch
# ----------------------

def stopped(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +s: P.Source, e: L.Is(W.near(m, P.strip(h), P.strip(k))))
  -> W.Sim<True{}, m, P.Res{P.Strayed{}, h, s, Nil{}}, P.Res{P.Strayed{}, k, s, Nil{}}>:
  W.Sim{Nil{}, e, {==}, {==}, {==}}

def step_veiled(hit: Bool, +d: P.Step, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(), +k: P.Heap(), +s: P.Source,
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_values(m, env, fnv)),
    +uh: {A.touches(d, env, h) == hit : Bool}, +uk: {A.touches(d, fnv, k) == hit : Bool})
  -> W.Sim<True{}, m, A.guard(hit, h, s, P.done(P.act(d, env, h), s)), A.guard(hit, k, s, P.done(P.act(d, fnv, k), s))>:
  match hit:
    case False{}:
      act_veiled(d, m, env, fnv, h, k, s, e, f, uh, uk)
    case True{}:
      stopped(m, h, k, s, e)

def ask_veiled(hit: Bool, +op: Nat, +sent: G.Graph, +v: G.Value, +w: G.Value, +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +s: P.Source,
    +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_value(m, v, w)))
  -> W.Sim<True{}, m, A.guard(hit, h, s, P.answered(P.ask(s, op, sent), h, v, op, sent)),
      A.guard(hit, k, s, P.answered(P.ask(s, op, sent), k, w, op, sent))>:
  match hit:
    case False{}:
      lift(m, P.answered(P.ask(s, op, sent), h, v, op, sent), P.answered(P.ask(s, op, sent), k, w, op, sent),
        (%answered_veiled(P.ask(s, op, sent), h, v, op, sent)
          : W.Sim<False{}, m, _, veiled_res(P.answered(P.ask(s, op, sent), k, w, op, sent))>
        %answered_veiled(P.ask(s, op, sent), k, w, op, sent)
          : W.Sim<False{}, m, P.answered(P.ask(s, op, sent), P.strip(h), v, op, sent), _>
        W.answered_same(P.ask(s, op, sent), m, P.strip(h), P.strip(k), v, w, op, sent, e, f)))
    case True{}:
      stopped(m, h, k, s, e)

def moved(fuel: Nat, code: P.Code, +p: P.Program(), +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(),
    +k: P.Heap(), +s: P.Source, +e: L.Is(W.near(m, P.strip(h), P.strip(k))), +f: L.Is(G.same_values(m, env, fnv)))
  -> W.Sim<True{}, m, A.watch(fuel, code, p, env, h, s), A.watch(fuel, code, p, fnv, k, s)>:
  match fuel code:
    case 0n code:
      W.Sim{Nil{}, e, {==}, {==}, {==}}
    case 1n+g P.Do{+d}:
      %touches_same(d, m, env, fnv, h, k, e, f)
        : W.Sim<True{}, m, A.guard(A.touches(d, env, h), h, s, P.done(P.act(d, env, h), s)), A.guard(_, k, s, P.done(P.act(d, fnv, k), s))>
      step_veiled(A.touches(d, env, h), d, m, env, fnv, h, k, s, e, f, {==},
        Equal.sym(Bool, A.touches(d, env, h), A.touches(d, fnv, k), touches_same(d, m, env, fnv, h, k, e, f)))
    case 1n+g P.Let{+a, +b}:
      +g1 = g
      W.sim_next(True{}, m, env, fnv, A.watch(g1, a, p, env, h, s), A.watch(g1, a, p, fnv, k, s),
        v => +h2 => +s2 => A.watch(g1, b, p, v <> env, h2, s2), v => +h2 => +s2 => A.watch(g1, b, p, v <> fnv, h2, s2), f,
        moved(g1, a, p, m, env, fnv, h, k, s, e, f),
        +m2 => +v => +w => +h2 => +k2 => +s2 => e2 => f2 => moved(g1, b, p, m2, v <> env, w <> fnv, h2, k2, s2, e2, f2))
    case 1n+g P.If{+x, +a, +b}:
      +g1 = g
      %W.truthy_same(m, G.pick(env, x), G.pick(fnv, x), O.pick_same(m, env, fnv, x, f))
        : W.Sim<True{}, m, A.watch(g1, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s),
            A.watch(g1, P.branch(_, a, b), p, fnv, k, s)>
      moved(g1, P.branch(P.truthy(G.pick(env, x)), a, b), p, m, env, fnv, h, k, s, e, f)
    case 1n+g P.Call{+c, +xs}:
      moved(g, P.body(p, c), p, m, P.locals(xs, env), P.locals(xs, fnv), h, k, s, e, W.locals_same(xs, m, env, fnv, f))
    case 1n+g P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +w = G.pick(fnv, x)
      +l = O.pick_same(m, env, fnv, x, f)
      +sent = P.capture(h, [v])
      %W.near_form(m, P.strip(h), P.strip(k), [v], [w], e, W.one_value(m, v, w, l))
        : W.Sim<True{}, m, A.guard(Bool.not(P.lossless_graph(sent)), h, s, P.answered(P.ask(s, op, sent), h, v, op, sent)),
            A.guard(Bool.not(P.lossless_graph(_)), k, s, P.answered(P.ask(s, op, _), k, w, op, _))>
      ask_veiled(Bool.not(P.lossless_graph(sent)), op, sent, v, w, m, h, k, s, e, l)
    case 1n+g P.Try{+a, +b}:
      +g1 = g
      W.sim_rescue(True{}, m, env, fnv, A.watch(g1, a, p, env, h, s), A.watch(g1, a, p, fnv, k, s),
        v => +h2 => +s2 => A.watch(g1, b, p, v <> env, h2, s2), v => +h2 => +s2 => A.watch(g1, b, p, v <> fnv, h2, s2), f,
        moved(g1, a, p, m, env, fnv, h, k, s, e, f),
        +m2 => +v => +w => +h2 => +k2 => +s2 => e2 => f2 => moved(g1, b, p, m2, v <> env, w <> fnv, h2, k2, s2, e2, f2))
