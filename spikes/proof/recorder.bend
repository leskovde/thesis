import Base

# A target method is ANY program in this small language, working on one field.
type Instr is Data:
  Set{v: Nat}
  AddArg{}
  Dec{}      # throws when the field is zero

type Out is Data:
  Ret{v: Nat}
  Thr{v: Nat}

type Res is Data:
  Res{post: Nat, out: Out}

type Call is Data:
  Call{on: Bool, arg: Nat}   # on: is the recorder attached during this call?

type Rec is Data:
  Rec{pre: Nat, arg: Nat, out: Out}

type Run is Data:
  Run{obs: List<&2, Res>, log: List<&2, Rec>}

def exec(body: List<&2, Instr>, +s: Nat, +a: Nat) -> Res:
  match body:
    case Nil{}:
      Res{s, Ret{s}}
    case Con{i, t}:
      match i:
        case Set{v}:
          exec(t, v, a)
        case AddArg{}:
          exec(t, Nat.add(s, a), a)
        case Dec{}:
          match s:
            case 0n:
              Res{0n, Thr{a}}
            case 1n+p:
              exec(t, p, a)

def post(r: Res) -> Nat:
  match r:
    case Res{s, o}:
      s

def out(r: Res) -> Out:
  match r:
    case Res{s, o}:
      o

def arg(c: Call) -> Nat:
  match c:
    case Call{on, a}:
      a

def on(c: Call) -> Bool:
  match c:
    case Call{o, a}:
      o

def obs(r: Run) -> List<&2, Res>:
  match r:
    case Run{o, l}:
      o

def log(r: Run) -> List<&2, Rec>:
  match r:
    case Run{o, l}:
      l

# The program without any recorder: everything it does, in order.
def plain(cs: List<&2, Call>, +body: List<&2, Instr>, +s: Nat) -> List<&2, Res>:
  match cs:
    case Nil{}:
      Nil{}
    case Con{+c, t}:
      +r = exec(body, s, arg(c))
      r <> plain(t, body, post(r))

def push(rest: Run, on: Bool, r: Res, k: Rec) -> Run:
  match rest:
    case Run{o, l}:
      match on:
        case True{}:
          Run{r <> o, k <> l}
        case False{}:
          Run{r <> o, l}

# The same program with a recorder that may attach and detach at any call.
def traced(cs: List<&2, Call>, +body: List<&2, Instr>, +s: Nat) -> Run:
  match cs:
    case Nil{}:
      Run{Nil{}, Nil{}}
    case Con{+c, t}:
      +r = exec(body, s, arg(c))
      push(traced(t, body, post(r)), on(c), r, Rec{s, arg(c), out(r)})

# A generated test: run the method again from the recorded state and argument.
def replay(k: Rec, body: List<&2, Instr>) -> Out:
  match k:
    case Rec{s, a, o}:
      out(exec(body, s, a))

def recorded(k: Rec) -> Out:
  match k:
    case Rec{s, a, o}:
      o

def replays(l: List<&2, Rec>, +body: List<&2, Instr>) -> List<&2, Out>:
  match l:
    case Nil{}:
      Nil{}
    case Con{k, t}:
      replay(k, body) <> replays(t, body)

def recordeds(l: List<&2, Rec>) -> List<&2, Out>:
  match l:
    case Nil{}:
      Nil{}
    case Con{k, t}:
      recorded(k) <> recordeds(t)

def rec_args(l: List<&2, Rec>) -> List<&2, Nat>:
  match l:
    case Nil{}:
      Nil{}
    case Con{k, t}:
      match k:
        case Rec{s, a, o}:
          a <> rec_args(t)

def keep(on: Bool, a: Nat, rest: List<&2, Nat>) -> List<&2, Nat>:
  match on:
    case True{}:
      a <> rest
    case False{}:
      rest

def on_args(cs: List<&2, Call>) -> List<&2, Nat>:
  match cs:
    case Nil{}:
      Nil{}
    case Con{+c, t}:
      keep(on(c), arg(c), on_args(t))
