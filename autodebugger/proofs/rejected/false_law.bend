import Base

# A false law with a plausible proof. If Bend ever accepts this file, its
# verdict on the real laws means nothing, and the build fails.
law every_number_is_zero:
  for x: Nat
  {x == 0n : Nat}

def every_number_is_zero(x):
  match x:
    case 0n:
      {==}
    case 1n+p:
      every_number_is_zero(p)
