import Base
import ./recorder.bend as R
import ./LAWS.bend as Laws

def obs_push(rest: R.Run, on: Bool, -r: R.Res, -k: R.Rec)
  -> {R.obs(R.push(rest, on, r, k)) == r <> R.obs(rest) : List<&2, R.Res>}:
  match rest:
    case R.Run{o, l}:
      match on:
        case True{}:
          {==}
        case False{}:
          {==}

def trans(-A: Data, -a: A, -b: A, -c: A, p: {a == b : A}, q: {b == c : A}) -> {a == c : A}:
  %q : {a == _ : A}
  p

def cong_cons(-A: Data, -h: A, -x: List<&2, A>, -y: List<&2, A>, e: {x == y : List<&2, A>})
  -> {h <> x == h <> y : List<&2, A>}:
  %e : {h <> x == h <> _ : List<&2, A>}
  {==}

def Laws.transparent(cs, body, s):
  match cs:
    case Nil{}:
      {==}
    case Con{+c, +t}:
      +r = R.exec(body, s, R.arg(c))
      +rest = R.traced(t, body, R.post(r))
      trans(List<&2, R.Res>,
        R.obs(R.push(rest, R.on(c), r, R.Rec{s, R.arg(c), R.out(r)})),
        r <> R.obs(rest),
        r <> R.plain(t, body, R.post(r)),
        obs_push(rest, R.on(c), r, R.Rec{s, R.arg(c), R.out(r)}),
        cong_cons(R.Res, r, R.obs(rest), R.plain(t, body, R.post(r)),
          Laws.transparent(t, body, R.post(r))))

def faithful_push(rest: R.Run, on: Bool, -r: R.Res, -s: Nat, -a: Nat, -body: List<&2, R.Instr>,
  ih: {R.replays(R.log(rest), body) == R.recordeds(R.log(rest)) : List<&2, R.Out>})
  -> {R.replays(R.log(R.push(rest, on, r, R.Rec{s, a, R.out(R.exec(body, s, a))})), body)
      == R.recordeds(R.log(R.push(rest, on, r, R.Rec{s, a, R.out(R.exec(body, s, a))}))) : List<&2, R.Out>}:
  match rest:
    case R.Run{o, l}:
      match on:
        case True{}:
          cong_cons(R.Out, R.out(R.exec(body, s, a)), R.replays(l, body), R.recordeds(l), ih)
        case False{}:
          ih

def Laws.faithful(cs, body, s):
  match cs:
    case Nil{}:
      {==}
    case Con{+c, +t}:
      +r = R.exec(body, s, R.arg(c))
      faithful_push(R.traced(t, body, R.post(r)), R.on(c), r, s, R.arg(c), body,
        Laws.faithful(t, body, R.post(r)))

def complete_push(rest: R.Run, on: Bool, -r: R.Res, -s: Nat, -a: Nat, -o2: R.Out, -xs: List<&2, Nat>,
  ih: {R.rec_args(R.log(rest)) == xs : List<&2, Nat>})
  -> {R.rec_args(R.log(R.push(rest, on, r, R.Rec{s, a, o2}))) == R.keep(on, a, xs) : List<&2, Nat>}:
  match rest:
    case R.Run{o, l}:
      match on:
        case True{}:
          cong_cons(Nat, a, R.rec_args(l), xs, ih)
        case False{}:
          ih

def Laws.complete(cs, body, s):
  match cs:
    case Nil{}:
      {==}
    case Con{+c, +t}:
      +r = R.exec(body, s, R.arg(c))
      complete_push(R.traced(t, body, R.post(r)), R.on(c), r, s, R.arg(c), R.out(r), R.on_args(t),
        Laws.complete(t, body, R.post(r)))
