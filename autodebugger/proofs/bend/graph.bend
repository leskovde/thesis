import Base

# The model of trace-model's Snapshot and CanonicalForm.
#
# A graph is a list of nodes; a reference is a position in that list, so
# sharing and cycles need no special case. `label` stands for everything a
# HeapNode holds besides its values (kind, class, field names, text) and `code`
# for the type and bits of a primitive.

type Value is Data:
  Null{}
  Prim{code: Nat}
  Ref{node: Nat}

type Node is Data:
  Node{label: Nat, values: List<&2, Value>}

type Graph is Data:
  Graph{nodes: List<&2, Node>, roots: List<&2, Value>}

def nodes(g: Graph) -> List<&2, Node>:
  match g:
    case Graph{ns, rs}:
      ns

def roots(g: Graph) -> List<&2, Value>:
  match g:
    case Graph{ns, rs}:
      rs

# Small tools
# -----------

def eq(a: Nat, b: Nat) -> Bool:
  match a b:
    case 0n 0n:
      True{}
    case 0n 1n+q:
      False{}
    case 1n+p 0n:
      False{}
    case 1n+p 1n+q:
      eq(p, q)

def lt(a: Nat, b: Nat) -> Bool:
  match a b:
    case 0n 0n:
      False{}
    case 0n 1n+q:
      True{}
    case 1n+p 0n:
      False{}
    case 1n+p 1n+q:
      lt(p, q)

def both(a: Bool, b: Bool) -> Bool:
  match a:
    case False{}:
      False{}
    case True{}:
      b

def either(a: Bool, b: Bool) -> Bool:
  match a:
    case False{}:
      b
    case True{}:
      True{}

# Do two yes/no answers agree?
def iff(a: Bool, b: Bool) -> Bool:
  match a b:
    case False{} False{}:
      True{}
    case False{} True{}:
      False{}
    case True{} False{}:
      False{}
    case True{} True{}:
      True{}

def size(-A: Data, xs: List<&2, A>) -> Nat:
  match xs:
    case Nil{}:
      0n
    case Con{x, t}:
      1n+size(A, t)

def join(-A: Data, xs: List<&2, A>, ys: List<&2, A>) -> List<&2, A>:
  match xs:
    case Nil{}:
      ys
    case Con{x, t}:
      x <> join(A, t, ys)

def has(xs: List<&2, Nat>, +i: Nat) -> Bool:
  match xs:
    case Nil{}:
      False{}
    case Con{x, t}:
      either(eq(i, x), has(t, i))

# The position of the first i in xs; the length of xs when there is none.
def index.at(hit: Bool, rest: Nat) -> Nat:
  match hit:
    case False{}:
      1n+rest
    case True{}:
      0n

def index(xs: List<&2, Nat>, +i: Nat) -> Nat:
  match xs:
    case Nil{}:
      0n
    case Con{x, t}:
      index.at(eq(i, x), index(t, i))

def find(ns: List<&2, Node>, i: Nat) -> Maybe<&2, Node>:
  match ns i:
    case Nil{} _:
      None{}
    case Con{n, t} 0n:
      Some{n}
    case Con{n, t} 1n+p:
      find(t, p)

def held(n: Maybe<&2, Node>) -> List<&2, Value>:
  match n:
    case None{}:
      Nil{}
    case Some{Node{l, vs}}:
      vs

# The canonical form
# ------------------

# CanonicalForm.visit: the nodes that vs refers to for the first time, in order.
def discover.step(hit: Bool, +i: Nat, seen: List<&2, Nat>,
    rest: List<&2, Nat> -> List<&2, Nat>) -> List<&2, Nat>:
  match hit:
    case False{}:
      i <> rest(join(Nat, seen, [i]))
    case True{}:
      rest(seen)

def discover(vs: List<&2, Value>, +seen: List<&2, Nat>) -> List<&2, Nat>:
  match vs:
    case Nil{}:
      Nil{}
    case Con{Null{}, t}:
      discover(t, seen)
    case Con{Prim{c}, t}:
      discover(t, seen)
    case Con{Ref{+i}, t}:
      discover.step(has(seen, i), i, seen, s => discover(t, s))

# The breadth-first queue: `seen` is Java's `order`, `todo` its unread part.
# One unit of fuel is one node; `order` gives as much fuel as there are nodes,
# which the proof shows to be enough.
def walk(fuel: Nat, todo: List<&2, Nat>, +seen: List<&2, Nat>, +ns: List<&2, Node>)
  -> List<&2, Nat>:
  match fuel todo:
    case 0n _:
      seen
    case 1n+f Nil{}:
      seen
    case 1n+f Con{i, rest}:
      +new = discover(held(find(ns, i)), seen)
      walk(f, join(Nat, rest, new), join(Nat, seen, new), ns)

# The reachable nodes, breadth first from the roots.
def order(+g: Graph) -> List<&2, Nat>:
  +new = discover(roots(g), Nil{})
  walk(size(Node, nodes(g)), new, new, nodes(g))

# Every reference replaced by its position in xs.
def rename(+xs: List<&2, Nat>, vs: List<&2, Value>) -> List<&2, Value>:
  match vs:
    case Nil{}:
      Nil{}
    case Con{Null{}, t}:
      Null{} <> rename(xs, t)
    case Con{Prim{c}, t}:
      Prim{c} <> rename(xs, t)
    case Con{Ref{i}, t}:
      Ref{index(xs, i)} <> rename(xs, t)

def rename_node(+xs: List<&2, Nat>, n: Maybe<&2, Node>) -> Node:
  match n:
    case None{}:
      Node{0n, Nil{}}
    case Some{Node{l, vs}}:
      Node{l, rename(xs, vs)}

def rename_nodes(picked: List<&2, Nat>, +xs: List<&2, Nat>, +ns: List<&2, Node>)
  -> List<&2, Node>:
  match picked:
    case Nil{}:
      Nil{}
    case Con{i, t}:
      rename_node(xs, find(ns, i)) <> rename_nodes(t, xs, ns)

# The graph g with its nodes listed, and numbered, in the order xs.
def renumber(+xs: List<&2, Nat>, +g: Graph) -> Graph:
  Graph{rename_nodes(xs, xs, nodes(g)), rename(xs, roots(g))}

def canonical(+g: Graph) -> Graph:
  renumber(order(g), g)

# What the laws talk about
# ------------------------

# Every reference points to a node that exists. Snapshot's constructor checks this.
def bounded(vs: List<&2, Value>, +n: Nat) -> Bool:
  match vs:
    case Nil{}:
      True{}
    case Con{Null{}, t}:
      bounded(t, n)
    case Con{Prim{c}, t}:
      bounded(t, n)
    case Con{Ref{i}, t}:
      both(lt(i, n), bounded(t, n))

def bounded_nodes(ns: List<&2, Node>, +n: Nat) -> Bool:
  match ns:
    case Nil{}:
      True{}
    case Con{Node{l, vs}, t}:
      both(bounded(vs, n), bounded_nodes(t, n))

def well_formed(+g: Graph) -> Bool:
  both(bounded(roots(g), size(Node, nodes(g))),
    bounded_nodes(nodes(g), size(Node, nodes(g))))

# A matching pairs nodes of a left graph with nodes of a right graph.
type Link is Data:
  Link{left: Nat, right: Nat}

def linked(m: List<&2, Link>, +i: Nat, +j: Nat) -> Bool:
  match m:
    case Nil{}:
      False{}
    case Con{Link{k, l}, t}:
      either(both(eq(i, k), eq(j, l)), linked(t, i, j))

# Equal contents, and references only between matched nodes.
def same_value(+m: List<&2, Link>, v: Value, w: Value) -> Bool:
  match v w:
    case Null{} Null{}:
      True{}
    case Null{} Prim{d}:
      False{}
    case Null{} Ref{j}:
      False{}
    case Prim{c} Null{}:
      False{}
    case Prim{c} Prim{d}:
      eq(c, d)
    case Prim{c} Ref{j}:
      False{}
    case Ref{i} Null{}:
      False{}
    case Ref{i} Prim{d}:
      False{}
    case Ref{i} Ref{j}:
      linked(m, i, j)

def same_values(+m: List<&2, Link>, vs: List<&2, Value>, ws: List<&2, Value>) -> Bool:
  match vs ws:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{w, wt}:
      False{}
    case Con{v, vt} Nil{}:
      False{}
    case Con{v, vt} Con{w, wt}:
      both(same_value(m, v, w), same_values(m, vt, wt))

# Both nodes exist and hold the same.
def same_node(+m: List<&2, Link>, a: Maybe<&2, Node>, b: Maybe<&2, Node>) -> Bool:
  match a b:
    case None{} _:
      False{}
    case Some{n} None{}:
      False{}
    case Some{Node{k, vs}} Some{Node{l, ws}}:
      both(eq(k, l), same_values(m, vs, ws))

def same_nodes(todo: List<&2, Link>, +m: List<&2, Link>, +ns: List<&2, Node>,
    +os: List<&2, Node>) -> Bool:
  match todo:
    case Nil{}:
      True{}
    case Con{Link{i, j}, t}:
      both(same_node(m, find(ns, i), find(os, j)), same_nodes(t, m, ns, os))

# The pair (i, j) is compatible with m: i is matched exactly where j is.
def fits(m: List<&2, Link>, +i: Nat, +j: Nat) -> Bool:
  match m:
    case Nil{}:
      True{}
    case Con{Link{k, l}, t}:
      both(iff(eq(i, k), eq(j, l)), fits(t, i, j))

def one_to_one(todo: List<&2, Link>, +m: List<&2, Link>) -> Bool:
  match todo:
    case Nil{}:
      True{}
    case Con{Link{i, j}, t}:
      both(fits(m, i, j), one_to_one(t, m))

# m shows that g and h have the same shape from their roots: the roots match,
# matched nodes hold the same, and no node is matched with two others. Every
# reachable node is matched, because matched nodes only refer to matched nodes.
# Unreachable nodes may differ.
def isomorphic(+m: List<&2, Link>, +g: Graph, +h: Graph) -> Bool:
  both(same_values(m, roots(g), roots(h)),
    both(one_to_one(m, m), same_nodes(m, m, nodes(g), nodes(h))))

# xs lists nodes of g without repetition, and includes everything reachable.
def distinct(xs: List<&2, Nat>) -> Bool:
  match xs:
    case Nil{}:
      True{}
    case Con{+x, +t}:
      both(Bool.not(has(t, x)), distinct(t))

def inside(vs: List<&2, Value>, +xs: List<&2, Nat>) -> Bool:
  match vs:
    case Nil{}:
      True{}
    case Con{Null{}, t}:
      inside(t, xs)
    case Con{Prim{c}, t}:
      inside(t, xs)
    case Con{Ref{i}, t}:
      both(has(xs, i), inside(t, xs))

def node_inside(n: Maybe<&2, Node>, +xs: List<&2, Nat>) -> Bool:
  match n:
    case None{}:
      False{}
    case Some{Node{l, vs}}:
      inside(vs, xs)

def nodes_inside(todo: List<&2, Nat>, +xs: List<&2, Nat>, +ns: List<&2, Node>) -> Bool:
  match todo:
    case Nil{}:
      True{}
    case Con{i, t}:
      both(node_inside(find(ns, i), xs), nodes_inside(t, xs, ns))

def covers(+xs: List<&2, Nat>, +g: Graph) -> Bool:
  both(distinct(xs), both(inside(roots(g), xs), nodes_inside(xs, xs, nodes(g))))

# What a program can observe
# --------------------------

def pick(vs: List<&2, Value>, i: Nat) -> Value:
  match vs i:
    case Nil{} _:
      Null{}
    case Con{v, t} 0n:
      v
    case Con{v, t} 1n+p:
      pick(t, p)

def values_of(+ns: List<&2, Node>, v: Value) -> List<&2, Value>:
  match v:
    case Null{}:
      Nil{}
    case Prim{c}:
      Nil{}
    case Ref{i}:
      held(find(ns, i))

# The value at the end of a path such as root 0, field 2, element 7.
# A path that does not exist ends in Null.
def follow(path: List<&2, Nat>, vs: List<&2, Value>, +ns: List<&2, Node>) -> Value:
  match path:
    case Nil{}:
      Null{}
    case Con{i, Nil{}}:
      pick(vs, i)
    case Con{i, Con{j, t}}:
      follow(j <> t, values_of(ns, pick(vs, i)), ns)

type Sight is Data:
  Nothing{}
  Number{code: Nat}
  Object{label: Nat}

def sight_node(n: Maybe<&2, Node>) -> Sight:
  match n:
    case None{}:
      Nothing{}
    case Some{Node{l, vs}}:
      Object{l}

def sight(+ns: List<&2, Node>, v: Value) -> Sight:
  match v:
    case Null{}:
      Nothing{}
    case Prim{c}:
      Number{c}
    case Ref{i}:
      sight_node(find(ns, i))

# What is at the end of a path.
def look(path: List<&2, Nat>, +g: Graph) -> Sight:
  sight(nodes(g), follow(path, roots(g), nodes(g)))

# Java's `==` between two values.
def identical(v: Value, w: Value) -> Bool:
  match v w:
    case Null{} Null{}:
      True{}
    case Null{} Prim{d}:
      False{}
    case Null{} Ref{j}:
      False{}
    case Prim{c} Null{}:
      False{}
    case Prim{c} Prim{d}:
      eq(c, d)
    case Prim{c} Ref{j}:
      False{}
    case Ref{i} Null{}:
      False{}
    case Ref{i} Prim{d}:
      False{}
    case Ref{i} Ref{j}:
      eq(i, j)

# Do two paths end at the same object (or equal number)?
def meet(p: List<&2, Nat>, q: List<&2, Nat>, +g: Graph) -> Bool:
  identical(follow(p, roots(g), nodes(g)), follow(q, roots(g), nodes(g)))
