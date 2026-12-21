import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./program.bend as P

# The recorder changes nothing and tells the truth.

def result(t: P.Traced) -> P.Res:
  match t:
    case P.Traced{r, k}:
      r

def recorder(t: P.Traced) -> P.Recorder:
  match t:
    case P.Traced{r, k}:
      k

def crossings(r: P.Res) -> List<&2, P.Crossing>:
  match r:
    case P.Res{o, h, s, xs}:
      xs

# Transparent
# -----------

def result_prefix(-xs: List<&2, P.Crossing>, t: P.Traced)
  -> {result(P.prefix_traced(xs, t)) == P.prefix(xs, result(t)) : P.Res}:
  match t:
    case P.Traced{r, k}:
      {==}

def Next() -> Type:
  G.Value -> P.Heap() -> P.Source -> P.Res

def NextTraced() -> Type:
  G.Value -> P.Heap() -> P.Source -> P.Recorder -> P.Traced

def Agree(k: NextTraced(), j: Next()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @+r: P.Recorder -> {result(k(v, h, s, r)) == j(v, h, s) : P.Res}

def prefix_agree(-xs: List<&2, P.Crossing>, t: P.Traced, -r: P.Res, e: {result(t) == r : P.Res})
  -> {result(P.prefix_traced(xs, t)) == P.prefix(xs, r) : P.Res}:
  %e : {result(P.prefix_traced(xs, t)) == P.prefix(xs, _) : P.Res}
  result_prefix(xs, t)

def next_agree(t: P.Traced, k: NextTraced(), -j: Next(), a: Agree(k, j))
  -> {result(P.next_traced(t, k)) == P.next(result(t), j) : P.Res}:
  match t:
    case P.Traced{P.Res{P.Returned{+v}, +h, +s, +xs}, +r}:
      prefix_agree(xs, k(v, h, s, r), j(v, h, s), a(v, h, s, r))
    case P.Traced{P.Res{P.Threw{v}, h, s, xs}, r}:
      {==}
    case P.Traced{P.Res{P.Unfinished{}, h, s, xs}, r}:
      {==}
    case P.Traced{P.Res{P.Strayed{}, h, s, xs}, r}:
      {==}

def rescue_agree(t: P.Traced, k: NextTraced(), -j: Next(), a: Agree(k, j))
  -> {result(P.rescue_traced(t, k)) == P.rescue(result(t), j) : P.Res}:
  match t:
    case P.Traced{P.Res{P.Returned{v}, h, s, xs}, r}:
      {==}
    case P.Traced{P.Res{P.Threw{+v}, +h, +s, +xs}, +r}:
      prefix_agree(xs, k(v, h, s, r), j(v, h, s), a(v, h, s, r))
    case P.Traced{P.Res{P.Unfinished{}, h, s, xs}, r}:
      {==}
    case P.Traced{P.Res{P.Strayed{}, h, s, xs}, r}:
      {==}

def left_result(-b: Bool, t: P.Traced) -> {result(P.left(b, t)) == result(t) : P.Res}:
  match t:
    case P.Traced{P.Res{o, h, s, xs}, k}:
      {==}

def noted_result(r: P.Res, -k: P.Recorder) -> {result(P.noted(r, k)) == r : P.Res}:
  match r:
    case P.Res{o, h, s, xs}:
      {==}

def transparent(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +source: P.Source,
    +probes: L.Nats(), +k: P.Recorder)
  -> {result(P.traced(fuel, code, p, env, h, source, probes, k)) == P.run(fuel, code, p, env, h, source) : P.Res}:
  match fuel code:
    case 0n code:
      {==}
    case 1n+f P.Do{s}:
      {==}
    case 1n+f P.Let{+a, +b}:
      +g = f
      %transparent(g, a, p, env, h, source, probes, k)
        : {result(P.next_traced(P.traced(g, a, p, env, h, source, probes, k),
              v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2)))
            == P.next(_, v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2)) : P.Res}
      next_agree(P.traced(g, a, p, env, h, source, probes, k),
        v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        +v => +h2 => +s2 => +k2 => transparent(g, b, p, v <> env, h2, s2, probes, k2))
    case 1n+f P.If{+x, +a, +b}:
      transparent(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, source, probes, k)
    case 1n+f P.Call{+m, +xs}:
      +g = f
      +args = P.locals(xs, env)
      +k2 = P.enter(G.has(probes, m), m, args, h, k)
      Equal.trans(P.Res,
        result(P.left(G.has(probes, m), P.traced(g, P.body(p, m), p, args, h, source, probes, k2))),
        result(P.traced(g, P.body(p, m), p, args, h, source, probes, k2)),
        P.run(g, P.body(p, m), p, args, h, source),
        left_result(G.has(probes, m), P.traced(g, P.body(p, m), p, args, h, source, probes, k2)),
        transparent(g, P.body(p, m), p, args, h, source, probes, k2))
    case 1n+f P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      noted_result(P.answered(P.ask(source, op, sent), h, v, op, sent), k)
    case 1n+f P.Try{+a, +b}:
      +g = f
      %transparent(g, a, p, env, h, source, probes, k)
        : {result(P.rescue_traced(P.traced(g, a, p, env, h, source, probes, k),
              v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2)))
            == P.rescue(_, v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2)) : P.Res}
      rescue_agree(P.traced(g, a, p, env, h, source, probes, k),
        v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        +v => +h2 => +s2 => +k2 => transparent(g, b, p, v <> env, h2, s2, probes, k2))

# Faithful, and complete or declared
# ----------------------------------

def Truths() -> Data:
  List<&2, P.Truth>

def Entries() -> Data:
  List<&2, P.Entry>

def Xs() -> Data:
  List<&2, P.Crossing>

def keep(hit: Bool, t: P.Truth, rest: Truths()) -> Truths():
  match hit:
    case False{}:
      rest
    case True{}:
      t <> rest

# The calls of probed methods.
def probed(+probes: L.Nats(), ts: Truths()) -> Truths():
  match ts:
    case Nil{}:
      Nil{}
    case Con{P.Truth{+m, a, h, r}, t}:
      keep(G.has(probes, m), P.Truth{m, a, h, r}, probed(probes, t))

# A saved entry holds exactly what happened; a dropped one names the method.
def HonestEntry(e: P.Entry, t: P.Truth) -> Data:
  match e t:
    case P.Saved{k} P.Truth{m, args, h, r}:
      {k == P.record(m, args, h, r) : P.Record}
    case P.Dropped{n} P.Truth{m, args, h, r}:
      {n == m : Nat}

# The log and the calls agree, one by one.
def Honest(es: Entries(), ts: Truths()) -> Data:
  match es ts:
    case Nil{} Nil{}:
      Unit
    case Nil{} Con{t, tt}:
      Empty
    case Con{e, et} Nil{}:
      Empty
    case Con{e, et} Con{t, tt}:
      Sigma<&2, &2, HonestEntry(e, t), _ => Honest(et, tt)>

def honest_join(es: Entries(), ts: Truths(), -fs: Entries(), -us: Truths(), a: Honest(es, ts), b: Honest(fs, us))
  -> Honest(G.join(P.Entry, es, fs), G.join(P.Truth, ts, us)):
  match es ts a:
    case Nil{} Nil{} a:
      b
    case Nil{} Con{t, tt} a:
      Empty.absurd(Honest(fs, t <> G.join(P.Truth, tt, us)), a)
    case Con{e, et} Nil{} a:
      Empty.absurd(Honest(e <> G.join(P.Entry, et, fs), us), a)
    case Con{e, et} Con{t, tt} Tuple{x, y}:
      (x, honest_join(et, tt, fs, us, y, b))

def open(k: P.Recorder) -> List<&2, P.Frame>:
  match k:
    case P.Recorder{o, l, p}:
      o

def log(k: P.Recorder) -> Entries():
  match k:
    case P.Recorder{o, l, p}:
      l

# From recorder a to recorder b, the running calls gained the crossings xs and
# the log gained honest entries for the calls ts.
type Told<-xs: List<&2, P.Crossing>, -ts: List<&2, P.Truth>, -a: P.Recorder, -b: P.Recorder> is Data:
  Told{
    new: List<&2, P.Entry>,
    opens: {open(b) == P.note_open(open(a), xs) : List<&2, P.Frame>},
    logs: {log(b) == G.join(P.Entry, log(a), new) : List<&2, P.Entry>},
    honest: Honest(new, ts)}

def note_none(o: List<&2, P.Frame>) -> {o == P.note_open(o, Nil{}) : List<&2, P.Frame>}:
  match o:
    case Nil{}:
      {==}
    case Con{P.Keeping{+m, +a, +b, +seen}, +t}:
      %Equal.sym(Xs(), G.join(P.Crossing, seen, Nil{}), seen, L.join_nil(P.Crossing, seen))
        : {P.Keeping{m, a, b, seen} <> t == P.Keeping{m, a, b, _} <> P.note_open(t, Nil{}) : List<&2, P.Frame>}
      L.cons(P.Frame, P.Keeping{m, a, b, seen}, t, P.note_open(t, Nil{}), note_none(t))
    case Con{P.Skipping{+m}, +t}:
      L.cons(P.Frame, P.Skipping{m}, t, P.note_open(t, Nil{}), note_none(t))

def note_twice(o: List<&2, P.Frame>, -xs: Xs(), -ys: Xs())
  -> {P.note_open(P.note_open(o, xs), ys) == P.note_open(o, G.join(P.Crossing, xs, ys)) : List<&2, P.Frame>}:
  match o:
    case Nil{}:
      {==}
    case Con{P.Keeping{+m, +a, +b, +seen}, +t}:
      %L.join_assoc(P.Crossing, seen, xs, ys)
        : {P.Keeping{m, a, b, G.join(P.Crossing, G.join(P.Crossing, seen, xs), ys)}
              <> P.note_open(P.note_open(t, xs), ys)
            == P.Keeping{m, a, b, _} <> P.note_open(t, G.join(P.Crossing, xs, ys)) : List<&2, P.Frame>}
      L.cons(P.Frame, P.Keeping{m, a, b, G.join(P.Crossing, G.join(P.Crossing, seen, xs), ys)},
        P.note_open(P.note_open(t, xs), ys), P.note_open(t, G.join(P.Crossing, xs, ys)), note_twice(t, xs, ys))
    case Con{P.Skipping{+m}, +t}:
      L.cons(P.Frame, P.Skipping{m}, P.note_open(P.note_open(t, xs), ys),
        P.note_open(t, G.join(P.Crossing, xs, ys)), note_twice(t, xs, ys))

def told_none(+k: P.Recorder) -> Told<Nil{}, Nil{}, k, k>:
  Told{Nil{}, note_none(open(k)), Equal.sym(Entries(), G.join(P.Entry, log(k), Nil{}), log(k), L.join_nil(P.Entry, log(k))), Unit{}}

def told_join(-xs: Xs(), -ys: Xs(), ts: Truths(), -us: Truths(), +a: P.Recorder, -b: P.Recorder, -c: P.Recorder,
    x: Told<xs, ts, a, b>, y: Told<ys, us, b, c>)
  -> Told<G.join(P.Crossing, xs, ys), G.join(P.Truth, ts, us), a, c>:
  match x y:
    case Told{+n1, +o1, +l1, +h1} Told{+n2, +o2, +l2, +h2}:
      Told{G.join(P.Entry, n1, n2),
        (%note_twice(open(a), xs, ys) : {open(c) == _ : List<&2, P.Frame>}
        %o1 : {open(c) == P.note_open(_, ys) : List<&2, P.Frame>}
        o2),
        (%L.join_assoc(P.Entry, log(a), n1, n2) : {log(c) == _ : Entries()}
        %l1 : {log(c) == G.join(P.Entry, _, n2) : Entries()}
        l2),
        honest_join(n1, ts, n2, us, h1, h2)}

def keep_join(b: Bool, -t: P.Truth, -xs: Truths(), -ys: Truths())
  -> {keep(b, t, G.join(P.Truth, xs, ys)) == G.join(P.Truth, keep(b, t, xs), ys) : Truths()}:
  match b:
    case False{}:
      {==}
    case True{}:
      {==}

def probed_join(+probes: L.Nats(), xs: Truths(), -ys: Truths())
  -> {probed(probes, G.join(P.Truth, xs, ys)) == G.join(P.Truth, probed(probes, xs), probed(probes, ys)) : Truths()}:
  match xs:
    case Nil{}:
      {==}
    case Con{P.Truth{+m, +a, +h, +r}, +t}:
      %keep_join(G.has(probes, m), P.Truth{m, a, h, r}, probed(probes, t), probed(probes, ys))
        : {keep(G.has(probes, m), P.Truth{m, a, h, r}, probed(probes, G.join(P.Truth, t, ys))) == _ : Truths()}
      Equal.cong(Truths(), Truths(), x => keep(G.has(probes, m), P.Truth{m, a, h, r}, x),
        probed(probes, G.join(P.Truth, t, ys)), G.join(P.Truth, probed(probes, t), probed(probes, ys)),
        probed_join(probes, t, ys))

def recorder_prefix(-xs: Xs(), t: P.Traced) -> {recorder(P.prefix_traced(xs, t)) == recorder(t) : P.Recorder}:
  match t:
    case P.Traced{r, k}:
      {==}

def crossings_prefix(-xs: Xs(), r: P.Res)
  -> {crossings(P.prefix(xs, r)) == G.join(P.Crossing, xs, crossings(r)) : Xs()}:
  match r:
    case P.Res{o, h, s, ys}:
      {==}

def NextCalls() -> Type:
  G.Value -> P.Heap() -> P.Source -> List<&2, P.Truth>

def ToldNext(+probes: L.Nats(), j: Next(), c: NextCalls(), k: NextTraced()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @+r: P.Recorder
    -> Told<crossings(j(v, h, s)), probed(probes, c(v, h, s)), r, recorder(k(v, h, s, r))>

# The run went on: put the two parts together.
def told_more(+probes: L.Nats(), -xs: Xs(), +cs: Truths(), -ds: Truths(), k: P.Recorder, -r: P.Recorder,
    t: P.Traced, q: P.Res, x: Told<xs, probed(probes, cs), k, r>,
    y: Told<crossings(q), probed(probes, ds), r, recorder(t)>)
  -> Told<crossings(P.prefix(xs, q)), probed(probes, G.join(P.Truth, cs, ds)), k, recorder(P.prefix_traced(xs, t))>:
  %Equal.sym(P.Recorder, recorder(P.prefix_traced(xs, t)), recorder(t), recorder_prefix(xs, t))
    : Told<crossings(P.prefix(xs, q)), probed(probes, G.join(P.Truth, cs, ds)), k, _>
  %Equal.sym(Xs(), crossings(P.prefix(xs, q)), G.join(P.Crossing, xs, crossings(q)), crossings_prefix(xs, q))
    : Told<_, probed(probes, G.join(P.Truth, cs, ds)), k, recorder(t)>
  %Equal.sym(Truths(), probed(probes, G.join(P.Truth, cs, ds)),
      G.join(P.Truth, probed(probes, cs), probed(probes, ds)), probed_join(probes, cs, ds))
    : Told<G.join(P.Crossing, xs, crossings(q)), _, k, recorder(t)>
  told_join(xs, crossings(q), probed(probes, cs), probed(probes, ds), k, r, recorder(t), x, y)

# The run ended here.
def told_end(+probes: L.Nats(), +xs: Xs(), +cs: Truths(), +k: P.Recorder, +r: P.Recorder,
    x: Told<xs, probed(probes, cs), k, r>) -> Told<xs, probed(probes, G.join(P.Truth, cs, Nil{})), k, r>:
  %Equal.sym(Truths(), G.join(P.Truth, cs, Nil{}), cs, L.join_nil(P.Truth, cs)) : Told<xs, probed(probes, _), k, r>
  x

def told_next(+probes: L.Nats(), +cs: Truths(), +k: P.Recorder, t: P.Traced, j: Next(), -c: NextCalls(),
    q: NextTraced(), x: Told<crossings(result(t)), probed(probes, cs), k, recorder(t)>, y: ToldNext(probes, j, c, q))
  -> Told<crossings(P.next(result(t), j)), probed(probes, G.join(P.Truth, cs, P.next_calls(result(t), c))), k,
      recorder(P.next_traced(t, q))>:
  match t:
    case P.Traced{P.Res{P.Returned{+v}, +h, +s, +xs}, +r}:
      told_more(probes, xs, cs, c(v, h, s), k, r, q(v, h, s, r), j(v, h, s), x, y(v, h, s, r))
    case P.Traced{P.Res{P.Threw{v}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)
    case P.Traced{P.Res{P.Unfinished{}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)
    case P.Traced{P.Res{P.Strayed{}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)

def told_rescue(+probes: L.Nats(), +cs: Truths(), +k: P.Recorder, t: P.Traced, j: Next(), -c: NextCalls(),
    q: NextTraced(), x: Told<crossings(result(t)), probed(probes, cs), k, recorder(t)>, y: ToldNext(probes, j, c, q))
  -> Told<crossings(P.rescue(result(t), j)), probed(probes, G.join(P.Truth, cs, P.rescue_calls(result(t), c))), k,
      recorder(P.rescue_traced(t, q))>:
  match t:
    case P.Traced{P.Res{P.Returned{v}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)
    case P.Traced{P.Res{P.Threw{+v}, +h, +s, +xs}, +r}:
      told_more(probes, xs, cs, c(v, h, s), k, r, q(v, h, s, r), j(v, h, s), x, y(v, h, s, r))
    case P.Traced{P.Res{P.Unfinished{}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)
    case P.Traced{P.Res{P.Strayed{}, h, s, +xs}, +r}:
      told_end(probes, xs, cs, k, r, x)

# One more honest entry at the end of the log.
def told_one(+xs: Xs(), +ts: Truths(), +t: P.Truth, +e: P.Entry, +o: List<&2, P.Frame>, +l: Entries(),
    +p: List<&2, Bool>, +l2: Entries(), +p2: List<&2, Bool>, +n: Entries(),
    +logs: {l2 == G.join(P.Entry, l, n) : Entries()}, h: Honest(n, ts), he: HonestEntry(e, t))
  -> Told<xs, G.join(P.Truth, ts, [t]), P.Recorder{o, l, p},
      P.Recorder{P.note_open(o, xs), G.join(P.Entry, l2, [e]), p2}>:
  Told{G.join(P.Entry, n, [e]), {==},
    (%L.join_assoc(P.Entry, l, n, [e]) : {G.join(P.Entry, l2, [e]) == _ : Entries()}
    %logs : {G.join(P.Entry, l2, [e]) == G.join(P.Entry, _, [e]) : Entries()}
    {==}),
    honest_join(n, ts, [e], [t], h, (he, Unit{}))}

def left_told(b: Bool, k: P.Recorder, t: P.Traced, +m: Nat, +args: P.Vals(), +h: P.Heap(), +ts: Truths(),
    x: Told<crossings(result(t)), ts, P.enter(b, m, args, h, k), recorder(t)>)
  -> Told<crossings(result(t)), G.join(P.Truth, ts, keep(b, P.Truth{m, args, h, result(t)}, Nil{})), k,
      recorder(P.left(b, t))>:
  match b k t x:
    case False{} P.Recorder{+o, +l, +p} P.Traced{P.Res{out, h2, s, +xs}, P.Recorder{+o2, +l2, +p2}} +x:
      %Equal.sym(Truths(), G.join(P.Truth, ts, Nil{}), ts, L.join_nil(P.Truth, ts))
        : Told<xs, _, P.Recorder{o, l, p}, P.Recorder{o2, l2, p2}>
      x
    case True{} P.Recorder{+o, +l, Nil{}} P.Traced{P.Res{+out, +h2, +s, +xs}, P.Recorder{+o2, +l2, +p2}}
        Told{+n, +opens, +logs, +hon}:
      %Equal.sym(List<&2, P.Frame>, o2, P.Skipping{m} <> P.note_open(o, xs), opens)
        : Told<xs, G.join(P.Truth, ts, [P.Truth{m, args, h, P.Res{out, h2, s, xs}}]), P.Recorder{o, l, Nil{}},
            P.leave(True{}, out, h2, P.Recorder{_, l2, p2})>
      told_one(xs, ts, P.Truth{m, args, h, P.Res{out, h2, s, xs}}, P.Dropped{m}, o, l, Nil{}, l2, p2, n, logs, hon, {==})
    case True{} P.Recorder{+o, +l, Con{False{}, +p}} P.Traced{P.Res{+out, +h2, +s, +xs}, P.Recorder{+o2, +l2, +p2}}
        Told{+n, +opens, +logs, +hon}:
      %Equal.sym(List<&2, P.Frame>, o2, P.Skipping{m} <> P.note_open(o, xs), opens)
        : Told<xs, G.join(P.Truth, ts, [P.Truth{m, args, h, P.Res{out, h2, s, xs}}]),
            P.Recorder{o, l, False{} <> p}, P.leave(True{}, out, h2, P.Recorder{_, l2, p2})>
      told_one(xs, ts, P.Truth{m, args, h, P.Res{out, h2, s, xs}}, P.Dropped{m}, o, l, False{} <> p, l2, p2, n, logs, hon, {==})
    case True{} P.Recorder{+o, +l, Con{True{}, +p}} P.Traced{P.Res{+out, +h2, +s, +xs}, P.Recorder{+o2, +l2, +p2}}
        Told{+n, +opens, +logs, +hon}:
      %Equal.sym(List<&2, P.Frame>, o2, P.Keeping{m, args, P.capture(h, args), xs} <> P.note_open(o, xs), opens)
        : Told<xs, G.join(P.Truth, ts, [P.Truth{m, args, h, P.Res{out, h2, s, xs}}]),
            P.Recorder{o, l, True{} <> p}, P.leave(True{}, out, h2, P.Recorder{_, l2, p2})>
      told_one(xs, ts, P.Truth{m, args, h, P.Res{out, h2, s, xs}},
        P.Saved{P.Record{m, P.capture(h, args), xs, P.ending(out, h2), P.capture(h2, args)}},
        o, l, True{} <> p, l2, p2, n, logs, hon, {==})

def noted_told(r: P.Res, k: P.Recorder) -> Told<crossings(r), Nil{}, k, recorder(P.noted(r, k))>:
  match r k:
    case P.Res{out, h, s, +xs} P.Recorder{+o, +l, +p}:
      Told{Nil{}, {==}, Equal.sym(Entries(), G.join(P.Entry, l, Nil{}), l, L.join_nil(P.Entry, l)), Unit{}}

def done_told(a: P.Act, -source: P.Source, +k: P.Recorder) -> Told<crossings(P.done(a, source)), Nil{}, k, k>:
  match a:
    case P.Act{o, h}:
      told_none(k)

# The whole run.
def honest(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +source: P.Source,
    +probes: L.Nats(), +k: P.Recorder)
  -> Told<crossings(P.run(fuel, code, p, env, h, source)), probed(probes, P.calls(fuel, code, p, env, h, source)), k,
      recorder(P.traced(fuel, code, p, env, h, source, probes, k))>:
  match fuel code:
    case 0n code:
      told_none(k)
    case 1n+f P.Do{+s}:
      done_told(P.act(s, env, h), source, k)
    case 1n+f P.Let{+a, +b}:
      +g = f
      +t = P.traced(g, a, p, env, h, source, probes, k)
      %transparent(g, a, p, env, h, source, probes, k)
        : Told<crossings(P.next(_, v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2))),
            probed(probes, G.join(P.Truth, P.calls(g, a, p, env, h, source),
              P.next_calls(_, v => +h2 => +s2 => P.calls(g, b, p, v <> env, h2, s2)))), k,
            recorder(P.next_traced(t, v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2)))>
      told_next(probes, P.calls(g, a, p, env, h, source), k, t,
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        v => +h2 => +s2 => P.calls(g, b, p, v <> env, h2, s2),
        v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2),
        (%Equal.sym(P.Res, result(t), P.run(g, a, p, env, h, source), transparent(g, a, p, env, h, source, probes, k))
          : Told<crossings(_), probed(probes, P.calls(g, a, p, env, h, source)), k, recorder(t)>
        honest(g, a, p, env, h, source, probes, k)),
        +v => +h2 => +s2 => +k2 => honest(g, b, p, v <> env, h2, s2, probes, k2))
    case 1n+f P.If{+x, +a, +b}:
      honest(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, source, probes, k)
    case 1n+f P.Call{+m, +xs}:
      +g = f
      +args = P.locals(xs, env)
      +k2 = P.enter(G.has(probes, m), m, args, h, k)
      +t = P.traced(g, P.body(p, m), p, args, h, source, probes, k2)
      +cs = P.calls(g, P.body(p, m), p, args, h, source)
      %Equal.sym(Truths(),
          probed(probes, G.join(P.Truth, cs, [P.Truth{m, args, h, P.run(g, P.body(p, m), p, args, h, source)}])),
          G.join(P.Truth, probed(probes, cs), probed(probes, [P.Truth{m, args, h, P.run(g, P.body(p, m), p, args, h, source)}])),
          probed_join(probes, cs, [P.Truth{m, args, h, P.run(g, P.body(p, m), p, args, h, source)}]))
        : Told<crossings(P.run(g, P.body(p, m), p, args, h, source)), _, k, recorder(P.left(G.has(probes, m), t))>
      %transparent(g, P.body(p, m), p, args, h, source, probes, k2)
        : Told<crossings(_), G.join(P.Truth, probed(probes, cs), probed(probes, [P.Truth{m, args, h, _}])), k,
            recorder(P.left(G.has(probes, m), t))>
      left_told(G.has(probes, m), k, t, m, args, h, probed(probes, cs),
        (%Equal.sym(P.Res, result(t), P.run(g, P.body(p, m), p, args, h, source),
            transparent(g, P.body(p, m), p, args, h, source, probes, k2))
          : Told<crossings(_), probed(probes, cs), k2, recorder(t)>
        honest(g, P.body(p, m), p, args, h, source, probes, k2)))
    case 1n+f P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      noted_told(P.answered(P.ask(source, op, sent), h, v, op, sent), k)
    case 1n+f P.Try{+a, +b}:
      +g = f
      +t = P.traced(g, a, p, env, h, source, probes, k)
      %transparent(g, a, p, env, h, source, probes, k)
        : Told<crossings(P.rescue(_, v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2))),
            probed(probes, G.join(P.Truth, P.calls(g, a, p, env, h, source),
              P.rescue_calls(_, v => +h2 => +s2 => P.calls(g, b, p, v <> env, h2, s2)))), k,
            recorder(P.rescue_traced(t, v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2)))>
      told_rescue(probes, P.calls(g, a, p, env, h, source), k, t,
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        v => +h2 => +s2 => P.calls(g, b, p, v <> env, h2, s2),
        v => h2 => s2 => k2 => P.traced(g, b, p, v <> env, h2, s2, probes, k2),
        (%Equal.sym(P.Res, result(t), P.run(g, a, p, env, h, source), transparent(g, a, p, env, h, source, probes, k))
          : Told<crossings(_), probed(probes, P.calls(g, a, p, env, h, source)), k, recorder(t)>
        honest(g, a, p, env, h, source, probes, k)),
        +v => +h2 => +s2 => +k2 => honest(g, b, p, v <> env, h2, s2, probes, k2))
