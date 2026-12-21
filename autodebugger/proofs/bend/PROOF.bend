import Base
import ./LAWS.bend as Laws
import ./graph.bend as G
import ./canonical.bend as C
import ./covering.bend as V
import ./matching.bend as M
import ./observing.bend as O

# The proof of every law. The work is in the imported files.

def Laws.same_shape_same_form(m, g, h, matched):
  C.same_shape(m, g, h, matched)

# The matching pairs the two breadth-first orders position by position.
def form_shape(+g: G.Graph, +h: G.Graph, +wg: {G.well_formed(g) == True{} : Bool},
    +wh: {G.well_formed(h) == True{} : Bool}, +same: {G.canonical(g) == G.canonical(h) : G.Graph})
  -> {G.isomorphic(M.pairs(G.order(g), G.order(h)), g, h) == True{} : Bool}:
  M.common_iso(G.order(g), G.order(h), g, h, V.order_covers(g, wg), V.order_covers(h, wh), same)

def Laws.same_form_same_shape(g, h, wg, wh, same):
  (M.pairs(G.order(g), G.order(h)), form_shape(g, h, wg, wh, same))

def Laws.renumbering_never_matters(xs, g, all):
  Equal.sym(G.Graph, G.canonical(g), G.canonical(G.renumber(xs, g)),
    C.same_shape(M.own(xs, xs), g, G.renumber(xs, g), M.own_iso(xs, g, all)))

def Laws.canonical_idempotent(g, w):
  Laws.renumbering_never_matters(G.order(g), g, V.order_covers(g, w))

def Laws.same_form_same_contents(path, g, h, wg, wh, same):
  O.look_same(path, M.pairs(G.order(g), G.order(h)), g, h, form_shape(g, h, wg, wh, same))

def Laws.same_form_same_sharing(p, q, g, h, wg, wh, same):
  O.meet_same(p, q, M.pairs(G.order(g), G.order(h)), g, h, form_shape(g, h, wg, wh, same))
