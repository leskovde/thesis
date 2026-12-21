import Base
import ./graph.bend as G

# The laws, in plain Bend. README.md explains each in words, with its
# assumptions and limits. Read `{a == b : T}` as "a equals b", `for` as "for
# every" and `exs` as "there is". A `for` over an equality is an assumption.

# The canonical form
# ------------------

# Graphs of the same shape have the same canonical form, however their nodes
# are numbered and whatever unreachable nodes they contain.
law same_shape_same_form:
  for +m: List<&2, G.Link>
  for +g: G.Graph
  for +h: G.Graph
  for +matched: {G.isomorphic(m, g, h) == True{} : Bool}
  {G.canonical(g) == G.canonical(h) : G.Graph}

# Graphs with the same canonical form have the same shape.
law same_form_same_shape:
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  exs m: List<&2, G.Link>
  {G.isomorphic(m, g, h) == True{} : Bool}

# Canonicalising twice changes nothing.
law canonical_idempotent:
  for +g: G.Graph
  for +w: {G.well_formed(g) == True{} : Bool}
  {G.canonical(G.canonical(g)) == G.canonical(g) : G.Graph}

# Listing the nodes in any other order xs, with or without garbage, and
# renumbering the references accordingly does not change the canonical form.
law renumbering_never_matters:
  for +xs: List<&2, Nat>
  for +g: G.Graph
  for +all: {G.covers(xs, g) == True{} : Bool}
  {G.canonical(G.renumber(xs, g)) == G.canonical(g) : G.Graph}

# Graphs with the same canonical form look the same at the end of every path ...
law same_form_same_contents:
  for +path: List<&2, Nat>
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  {G.look(path, g) == G.look(path, h) : G.Sight}

# ... and two paths meet in one exactly when they meet in the other.
law same_form_same_sharing:
  for +p: List<&2, Nat>
  for +q: List<&2, Nat>
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  {G.meet(p, q, g) == G.meet(p, q, h) : Bool}
