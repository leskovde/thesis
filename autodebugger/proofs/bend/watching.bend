import Base
import ./graph.bend as G
import ./program.bend as P

# The program under watch, for replays from snapshots with gaps. A snapshot
# keeps an object that cannot be saved (label 0) but not what it holds. The
# watch lets a run pass such an object around, compare it and store it. It stops
# the run where it reads or writes a field of one, or hands one to the outside
# world. Handlers do not see this stop.

def is_zero(l: Nat) -> Bool:
  match l:
    case 0n:
      True{}
    case 1n+k:
      False{}

def is_unsaved(n: Maybe<&2, G.Node>) -> Bool:
  match n:
    case None{}:
      False{}
    case Some{G.Node{l, vs}}:
      is_zero(l)

# v is an object that cannot be saved.
def sealed(v: G.Value, h: P.Heap()) -> Bool:
  match v:
    case G.Null{}:
      False{}
    case G.Prim{c}:
      False{}
    case G.Ref{i}:
      is_unsaved(G.find(h, i))

def touches(step: P.Step, env: P.Vals(), h: P.Heap()) -> Bool:
  match step:
    case P.Local{x}:
      False{}
    case P.Number{n}:
      False{}
    case P.Nothing{}:
      False{}
    case P.Same{x, y}:
      False{}
    case P.Plus{x, y}:
      False{}
    case P.New{l, xs}:
      False{}
    case P.Get{x, i}:
      sealed(G.pick(env, x), h)
    case P.Put{x, i, y}:
      sealed(G.pick(env, x), h)
    case P.Throw{x}:
      False{}

# Stop, or go on with r.
def guard(stop: Bool, h: P.Heap(), source: P.Source, r: P.Res) -> P.Res:
  match stop:
    case False{}:
      r
    case True{}:
      P.Res{P.Strayed{}, h, source, Nil{}}

# P.run under watch.
def watch(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +source: P.Source) -> P.Res:
  match fuel code:
    case 0n _:
      P.Res{P.Unfinished{}, h, source, Nil{}}
    case 1n+f P.Do{+s}:
      guard(touches(s, env, h), h, source, P.done(P.act(s, env, h), source))
    case 1n+f P.Let{a, b}:
      +g = f
      P.next(watch(g, a, p, env, h, source), v => +h2 => +s2 => watch(g, b, p, v <> env, h2, s2))
    case 1n+f P.If{x, a, b}:
      watch(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, source)
    case 1n+f P.Call{m, xs}:
      watch(f, P.body(p, m), p, P.locals(xs, env), h, source)
    case 1n+f P.Ask{+op, x}:
      +v = G.pick(env, x)
      +sent = P.capture(h, [v])
      guard(Bool.not(P.lossless_graph(sent)), h, source, P.answered(P.ask(source, op, sent), h, v, op, sent))
    case 1n+f P.Try{a, b}:
      +g = f
      P.rescue(watch(g, a, p, env, h, source), v => +h2 => +s2 => watch(g, b, p, v <> env, h2, s2))
