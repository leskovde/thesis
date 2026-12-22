import Base

# A law without a proof.
law zero_plus:
  for x: Nat
  {Nat.add(x, 0n) == x : Nat}
