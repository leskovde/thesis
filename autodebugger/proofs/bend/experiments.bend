import Base

# What experiments can say about a program if they only show right or wrong.

# An experimenter that tries states of type S and in the end outputs an O, for
# example a condition, a fix or a report. It is adaptive: what it does next
# depends on every answer so far. A state may well be a call together with the
# state it starts from.
type Experimenter<-S: Data, -O: Data> is Data:
  Stop{output: O}
  Try{state: S, if_right: Experimenter<S, O>, if_wrong: Experimenter<S, O>}

def follow(wrong: Bool, if_right: Data, if_wrong: Data) -> Data:
  match wrong:
    case False{}:
      if_right
    case True{}:
      if_wrong

# If the program is wrong exactly in the states `wrong`, e outputs o. At each
# try there is an answer, it is the one for that state, and e goes on with it.
def Outputs(-S: Data, -O: Data, e: Experimenter<S, O>, -wrong: S -> Bool, +o: O) -> Data:
  match e:
    case Stop{x}:
      {x == o : O}
    case Try{+s, a, b}:
      Sigma<&2, &2, Bool, answer => Sigma<&2, &2, {wrong(s) == answer : Bool},
        _ => follow(answer, Outputs(S, O, a, wrong, o), Outputs(S, O, b, wrong, o))>>
