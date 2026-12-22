import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./matching.bend as M
import ./snapshot.bend as S

# Snapshots reduce to graphs whose roots are all entry points.

def Statics() -> Data:
  List<&2, S.Static>

def rename_join(vs: M.Vals(), -ws: M.Vals(), +xs: L.Nats())
  -> {G.rename(xs, G.join(G.Value, vs, ws)) == G.join(G.Value, G.rename(xs, vs), G.rename(xs, ws)) : M.Vals()}:
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, +t}:
      L.cons(G.Value, G.Null{}, G.rename(xs, G.join(G.Value, t, ws)), G.join(G.Value, G.rename(xs, t), G.rename(xs, ws)),
        rename_join(t, ws, xs))
    case Con{G.Prim{c}, +t}:
      L.cons(G.Value, G.Prim{c}, G.rename(xs, G.join(G.Value, t, ws)), G.join(G.Value, G.rename(xs, t), G.rename(xs, ws)),
        rename_join(t, ws, xs))
    case Con{G.Ref{i}, +t}:
      L.cons(G.Value, G.Ref{G.index(xs, i)}, G.rename(xs, G.join(G.Value, t, ws)),
        G.join(G.Value, G.rename(xs, t), G.rename(xs, ws)), rename_join(t, ws, xs))

def values_renamed(ss: Statics(), +xs: L.Nats())
  -> {G.rename(xs, S.static_values(ss)) == S.static_values(S.rename_statics(xs, ss)) : M.Vals()}:
  match ss:
    case Nil{}:
      {==}
    case Con{S.Static{n, G.Null{}}, +t}:
      L.cons(G.Value, G.Null{}, G.rename(xs, S.static_values(t)), S.static_values(S.rename_statics(xs, t)), values_renamed(t, xs))
    case Con{S.Static{n, G.Prim{c}}, +t}:
      L.cons(G.Value, G.Prim{c}, G.rename(xs, S.static_values(t)), S.static_values(S.rename_statics(xs, t)), values_renamed(t, xs))
    case Con{S.Static{n, G.Ref{i}}, +t}:
      L.cons(G.Value, G.Ref{G.index(xs, i)}, G.rename(xs, S.static_values(t)), S.static_values(S.rename_statics(xs, t)),
        values_renamed(t, xs))

def names_renamed(ss: Statics(), -xs: L.Nats())
  -> {S.static_names(S.rename_statics(xs, ss)) == S.static_names(ss) : L.Nats()}:
  match ss:
    case Nil{}:
      {==}
    case Con{S.Static{n, G.Null{}}, +t}:
      L.cons(Nat, n, S.static_names(S.rename_statics(xs, t)), S.static_names(t), names_renamed(t, xs))
    case Con{S.Static{n, G.Prim{c}}, +t}:
      L.cons(Nat, n, S.static_names(S.rename_statics(xs, t)), S.static_names(t), names_renamed(t, xs))
    case Con{S.Static{n, G.Ref{i}}, +t}:
      L.cons(Nat, n, S.static_names(S.rename_statics(xs, t)), S.static_names(t), names_renamed(t, xs))

def size_renamed(vs: M.Vals(), -xs: L.Nats()) -> {G.size(G.Value, G.rename(xs, vs)) == G.size(G.Value, vs) : Nat}:
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, +t}:
      Equal.cong(Nat, Nat, n => 1n+n, G.size(G.Value, G.rename(xs, t)), G.size(G.Value, t), size_renamed(t, xs))
    case Con{G.Prim{c}, +t}:
      Equal.cong(Nat, Nat, n => 1n+n, G.size(G.Value, G.rename(xs, t)), G.size(G.Value, t), size_renamed(t, xs))
    case Con{G.Ref{i}, +t}:
      Equal.cong(Nat, Nat, n => 1n+n, G.size(G.Value, G.rename(xs, t)), G.size(G.Value, t), size_renamed(t, xs))

# Renumbering a snapshot renumbers its graph of entry points.
def entries_renumbered(s: S.Snapshot, +xs: L.Nats())
  -> {G.renumber(xs, S.entries(s)) == S.entries(S.renumbered(xs, s)) : G.Graph}:
  match s:
    case S.Snapshot{+ns, +rs, +ss}:
      %values_renamed(ss, xs)
        : {G.renumber(xs, S.entries(S.Snapshot{ns, rs, ss}))
            == G.Graph{G.rename_nodes(xs, xs, ns), G.join(G.Value, G.rename(xs, rs), _)} : G.Graph}
      Equal.cong(M.Vals(), G.Graph, x => G.Graph{G.rename_nodes(xs, xs, ns), x},
        G.rename(xs, G.join(G.Value, rs, S.static_values(ss))),
        G.join(G.Value, G.rename(xs, rs), G.rename(xs, S.static_values(ss))), rename_join(rs, S.static_values(ss), xs))

def same_entries_renamed(s: S.Snapshot, +xs: L.Nats()) -> S.SameEntries(S.renumbered(xs, s), s):
  match s:
    case S.Snapshot{+ns, +rs, +ss}:
      (size_renamed(rs, xs), names_renamed(ss, xs))

# Equal joined lists with first parts of equal length have equal parts.
def split_first(a: M.Vals(), b: M.Vals(), -x: M.Vals(), -y: M.Vals(), +n: {G.size(G.Value, a) == G.size(G.Value, b) : Nat},
    +e: {G.join(G.Value, a, x) == G.join(G.Value, b, y) : M.Vals()}) -> {a == b : M.Vals()}:
  match a b:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{w, bt}:
      L.zero_not_succ({Nil{} == w <> bt : M.Vals()}, G.size(G.Value, bt), n)
    case Con{v, at} Nil{}:
      L.zero_not_succ({v <> at == Nil{} : M.Vals()}, G.size(G.Value, at), Equal.sym(Nat, 1n+G.size(G.Value, at), 0n, n))
    case Con{v, +at} Con{w, +bt}:
      L.cons2(G.Value, v, w, at, bt, L.head_eq(G.Value, v, w, G.join(G.Value, at, x), G.join(G.Value, bt, y), e),
        split_first(at, bt, x, y, L.succ_inj(G.size(G.Value, at), G.size(G.Value, bt), n),
          L.rest_eq(G.Value, v, w, G.join(G.Value, at, x), G.join(G.Value, bt, y), e)))

def split_second(a: M.Vals(), b: M.Vals(), -x: M.Vals(), -y: M.Vals(), +n: {G.size(G.Value, a) == G.size(G.Value, b) : Nat},
    +e: {G.join(G.Value, a, x) == G.join(G.Value, b, y) : M.Vals()}) -> {x == y : M.Vals()}:
  match a b:
    case Nil{} Nil{}:
      e
    case Nil{} Con{w, bt}:
      L.zero_not_succ({x == y : M.Vals()}, G.size(G.Value, bt), n)
    case Con{v, at} Nil{}:
      L.zero_not_succ({x == y : M.Vals()}, G.size(G.Value, at), Equal.sym(Nat, 1n+G.size(G.Value, at), 0n, n))
    case Con{v, +at} Con{w, +bt}:
      split_second(at, bt, x, y, L.succ_inj(G.size(G.Value, at), G.size(G.Value, bt), n),
        L.rest_eq(G.Value, v, w, G.join(G.Value, at, x), G.join(G.Value, bt, y), e))

# Static fields are their names and values.
def statics_eq(a: Statics(), b: Statics(), +n: {S.static_names(a) == S.static_names(b) : L.Nats()},
    +v: {S.static_values(a) == S.static_values(b) : M.Vals()}) -> {a == b : Statics()}:
  match a b:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{S.Static{m, w}, bt}:
      L.nil_not_con(Nat, {Nil{} == S.Static{m, w} <> bt : Statics()}, m, S.static_names(bt), n)
    case Con{S.Static{m, w}, at} Nil{}:
      L.con_not_nil(Nat, {S.Static{m, w} <> at == Nil{} : Statics()}, m, S.static_names(at), n)
    case Con{S.Static{+m, +w}, +at} Con{S.Static{+o, +u}, +bt}:
      %L.head_eq(Nat, m, o, S.static_names(at), S.static_names(bt), n)
        : {S.Static{m, w} <> at == S.Static{_, u} <> bt : Statics()}
      %L.head_eq(G.Value, w, u, S.static_values(at), S.static_values(bt), v)
        : {S.Static{m, w} <> at == S.Static{m, _} <> bt : Statics()}
      L.cons(S.Static, S.Static{m, w}, at, bt,
        statics_eq(at, bt, L.rest_eq(Nat, m, o, S.static_names(at), S.static_names(bt), n),
          L.rest_eq(G.Value, w, u, S.static_values(at), S.static_values(bt), v)))

# Snapshots with equal graphs of entry points and the same entries are equal.
def entries_injective(s: S.Snapshot, t: S.Snapshot, a: S.SameEntries(s, t), +e: {S.entries(s) == S.entries(t) : G.Graph})
  -> {s == t : S.Snapshot}:
  match s t a:
    case S.Snapshot{+ns, +rs, +ss} S.Snapshot{+os, +qs, +us} Tuple{+n, +m}:
      +j = Equal.cong(G.Graph, M.Vals(), G.roots, S.entries(S.Snapshot{ns, rs, ss}), S.entries(S.Snapshot{os, qs, us}), e)
      %Equal.cong(G.Graph, List<&2, G.Node>, G.nodes, S.entries(S.Snapshot{ns, rs, ss}), S.entries(S.Snapshot{os, qs, us}), e)
        : {S.Snapshot{ns, rs, ss} == S.Snapshot{_, qs, us} : S.Snapshot}
      %split_first(rs, qs, S.static_values(ss), S.static_values(us), n, j)
        : {S.Snapshot{ns, rs, ss} == S.Snapshot{ns, _, us} : S.Snapshot}
      %statics_eq(ss, us, m, split_second(rs, qs, S.static_values(ss), S.static_values(us), n, j))
        : {S.Snapshot{ns, rs, ss} == S.Snapshot{ns, rs, _} : S.Snapshot}
      {==}

def entries_trans(+s: S.Snapshot, +t: S.Snapshot, +u: S.Snapshot, a: S.SameEntries(s, t), b: S.SameEntries(t, u)) -> S.SameEntries(s, u):
  match a b:
    case Tuple{n, m} Tuple{o, q}:
      (Equal.trans(Nat, G.size(G.Value, S.call_roots(s)), G.size(G.Value, S.call_roots(t)), G.size(G.Value, S.call_roots(u)), n, o),
        Equal.trans(L.Nats(), S.static_names(S.statics(s)), S.static_names(S.statics(t)), S.static_names(S.statics(u)), m, q))

def entries_sym(+s: S.Snapshot, +t: S.Snapshot, a: S.SameEntries(s, t)) -> S.SameEntries(t, s):
  match a:
    case Tuple{n, m}:
      (Equal.sym(Nat, G.size(G.Value, S.call_roots(s)), G.size(G.Value, S.call_roots(t)), n),
        Equal.sym(L.Nats(), S.static_names(S.statics(s)), S.static_names(S.statics(t)), m))

# The canonical form of the entry points is that of the graph.
def canonical_entries(+s: S.Snapshot) -> {G.canonical(S.entries(s)) == S.entries(S.canonical(s)) : G.Graph}:
  entries_renumbered(s, G.order(S.entries(s)))

def same_form(+s: S.Snapshot, +t: S.Snapshot, a: S.SameEntries(s, t),
    +e: {G.canonical(S.entries(s)) == G.canonical(S.entries(t)) : G.Graph}) -> {S.canonical(s) == S.canonical(t) : S.Snapshot}:
  entries_injective(S.canonical(s), S.canonical(t),
    entries_trans(S.canonical(s), s, S.canonical(t), same_entries_renamed(s, G.order(S.entries(s))),
      entries_trans(s, t, S.canonical(t), a, entries_sym(S.canonical(t), t, same_entries_renamed(t, G.order(S.entries(t)))))),
    (%canonical_entries(s) : {_ == S.entries(S.canonical(t)) : G.Graph}
    %canonical_entries(t) : {G.canonical(S.entries(s)) == _ : G.Graph}
    e))

def form_entries(+s: S.Snapshot, +t: S.Snapshot, +e: {S.canonical(s) == S.canonical(t) : S.Snapshot}) -> S.SameEntries(s, t):
  entries_trans(s, S.canonical(t), t,
    (%e : S.SameEntries(s, _)
    entries_sym(S.canonical(s), s, same_entries_renamed(s, G.order(S.entries(s))))),
    same_entries_renamed(t, G.order(S.entries(t))))

def form_graph(+s: S.Snapshot, +t: S.Snapshot, +e: {S.canonical(s) == S.canonical(t) : S.Snapshot})
  -> {G.canonical(S.entries(s)) == G.canonical(S.entries(t)) : G.Graph}:
  %Equal.sym(G.Graph, G.canonical(S.entries(s)), S.entries(S.canonical(s)), canonical_entries(s))
    : {_ == G.canonical(S.entries(t)) : G.Graph}
  %Equal.sym(G.Graph, G.canonical(S.entries(t)), S.entries(S.canonical(t)), canonical_entries(t))
    : {S.entries(S.canonical(s)) == _ : G.Graph}
  Equal.cong(S.Snapshot, G.Graph, S.entries, S.canonical(s), S.canonical(t), e)
