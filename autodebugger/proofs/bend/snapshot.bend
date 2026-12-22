import Base
import ./graph.bend as G

# trace-model's Snapshot: a graph with two kinds of entry points, the roots of
# the call by position and static fields by name.

type Static is Data:
  Static{name: Nat, value: G.Value}       # name: the class and the field

# Statics are listed in the order of their names; Snapshot's constructor sorts.
type Snapshot is Data:
  Snapshot{nodes: List<&2, G.Node>, roots: List<&2, G.Value>, statics: List<&2, Static>}

def static_values(ss: List<&2, Static>) -> List<&2, G.Value>:
  match ss:
    case Nil{}:
      Nil{}
    case Con{Static{n, v}, t}:
      v <> static_values(t)

def static_names(ss: List<&2, Static>) -> List<&2, Nat>:
  match ss:
    case Nil{}:
      Nil{}
    case Con{Static{n, v}, t}:
      n <> static_names(t)

# All entry points in the order in which CanonicalForm visits them.
def entries(s: Snapshot) -> G.Graph:
  match s:
    case Snapshot{ns, rs, ss}:
      G.Graph{ns, G.join(G.Value, rs, static_values(ss))}

def call_roots(s: Snapshot) -> List<&2, G.Value>:
  match s:
    case Snapshot{ns, rs, ss}:
      rs

def statics(s: Snapshot) -> List<&2, Static>:
  match s:
    case Snapshot{ns, rs, ss}:
      ss

def rename_static(+xs: List<&2, Nat>, s: Static) -> Static:
  match s:
    case Static{n, G.Null{}}:
      Static{n, G.Null{}}
    case Static{n, G.Prim{c}}:
      Static{n, G.Prim{c}}
    case Static{n, G.Ref{i}}:
      Static{n, G.Ref{G.index(xs, i)}}

def rename_statics(+xs: List<&2, Nat>, ss: List<&2, Static>) -> List<&2, Static>:
  match ss:
    case Nil{}:
      Nil{}
    case Con{s, t}:
      rename_static(xs, s) <> rename_statics(xs, t)

def renumbered(+xs: List<&2, Nat>, s: Snapshot) -> Snapshot:
  match s:
    case Snapshot{+ns, rs, ss}:
      Snapshot{G.rename_nodes(xs, xs, ns), G.rename(xs, rs), rename_statics(xs, ss)}

# CanonicalForm.of.
def canonical(+s: Snapshot) -> Snapshot:
  renumbered(G.order(entries(s)), s)

def well_formed(+s: Snapshot) -> Bool:
  G.well_formed(entries(s))

# The same number of roots and the same static fields.
def SameEntries(+s: Snapshot, +t: Snapshot) -> Data:
  Sigma<&2, &2, {G.size(G.Value, call_roots(s)) == G.size(G.Value, call_roots(t)) : Nat},
    _ => {static_names(statics(s)) == static_names(statics(t)) : List<&2, Nat>}>
