import Base
import ./recorder.bend as R

# LAW 1: recording never changes what the program does.
law transparent:
  for cs: List<&2, R.Call>
  for +body: List<&2, R.Instr>
  for +s: Nat
  {R.obs(R.traced(cs, body, s)) == R.plain(cs, body, s) : List<&2, R.Res>}

# LAW 2: every generated test reproduces the recorded result or exception.
law faithful:
  for cs: List<&2, R.Call>
  for +body: List<&2, R.Instr>
  for +s: Nat
  {R.replays(R.log(R.traced(cs, body, s)), body) == R.recordeds(R.log(R.traced(cs, body, s))) : List<&2, R.Out>}

# LAW 3: while attached, every call is recorded once, in order; none invented.
law complete:
  for cs: List<&2, R.Call>
  for +body: List<&2, R.Instr>
  for +s: Nat
  {R.rec_args(R.log(R.traced(cs, body, s))) == R.on_args(cs) : List<&2, Nat>}
