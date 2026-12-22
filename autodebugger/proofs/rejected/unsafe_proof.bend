import Base

# A proof of nothing by endless recursion.
@unsafe
def anything(x: Nat) -> Empty:
  anything(x)
