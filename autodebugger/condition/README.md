# Conditions

An explanation is stated as a **condition**: a small Java predicate over the state before a call. It
claims that *a call goes wrong exactly when the condition holds*. This module looks for a call that
says otherwise. See [DESIGN](../docs/DESIGN.md) for why.

```java
import org.example.billing.*;

class Cash {
  static boolean wrong(Order order) { return order.payment() == Payment.CASH; }
}
```

```sh
autodebugger refute billing.adbg VatTotals --condition Cash.java \
  --classpath buggy --fixed-classpath fixed --held-out later.adbg
```

## Two roles

| | Judgement | Condition |
|---|---|---|
| Says | whether a call went right (HIT) or wrong (MISS) | whether it will go wrong |
| Trust | trusted: another version, or a pinned property | **untrusted**: from a person or an AI agent |
| Sees | state before, outcome, state after | state before |
| Class path | its own | the program under investigation, nothing else |
| If it misbehaves | the call is not comparable | the condition is refused |

The source holds exactly one `static boolean` method that is not private and takes the arguments of
the investigated method, optionally after its receiver. `ConditionCompiler` compiles it in memory,
without annotation processors. It runs only in a replay worker of its own, with a time limit.

A condition is **refused**, and nothing is said about it, if it

- changes the state it was given (the state is captured again and compared),
- meets the outside world: clock, random numbers, files and all else in the boundary catalogue,
- calls the investigated method, directly or through application code. The method is rewritten to
  fail in the condition's loader, and catching the exception does not help,
- replaces a class of the program, runs too long, overflows the stack, or
- has no value (throws) on a recorded call. It could otherwise avoid the calls where it is wrong. On a
  created input this is only counted.

A condition may look at a state with [gaps](../replayer/README.md#gaps) as long as it reads none. If it
does, or needs an order or identity that recordings do not tell, it has **no value** there, whatever
it does with the error. That is counted, and printed with the result. If it has no value on any recorded
call, it is refused. Nothing is created from calls with gaps, and held-out calls with gaps count as not
comparable.

This is no sandbox for hostile code; see [replayer](../replayer/README.md#isolation-and-effects).
Copying the method's code into the condition is allowed, and cannot be noticed.

## The search

1. **Recorded calls.** `Cohort` replays and judges each once. All are tried. The smallest call on
   which condition and outcome disagree is the counterexample, and no input is created.
2. **Created inputs**, if all recorded calls agree. Sources are wrong calls in random order, each
   followed by the right call most like it. From each source:
   - the [contrast search](../contrast/README.md) goes to the nearest call of the other outcome and
     reduces the difference. Every step is tried. If condition and outcome agree on all steps they flip
     at the same place, so this tests edits that flip either of them.
   - then one edit at a time, taking the places in turn; values from 64 other recorded calls first,
     invented ones last.
   The search stops at a counterexample made of recorded values. After one with an invented value it
   goes on, and falls back on it. Edits are then left out while it stays a counterexample.

Created inputs keep objects of the JDK whole (see [contrast](../contrast/README.md)). If two versions
both throw on a created input, the input is not comparable.

## The answer

- `REFUTED`, with a counterexample. *Too wide*: the condition holds, the call goes right. *Too narrow*:
  the other way round. Its input is `RECORDED` (it happened), `BORROWED` (recorded values in a new
  mixture) or `INVENTED`. **The last two may be impossible in the real program.** The refuter cannot
  tell, so whoever reads it must.
- `SURVIVED`. **Never a proof.** The counts say how hard it was tried.
- `UNTESTED`: no counterexample, but only one outcome or one value of the condition was seen.

One counterexample refutes, however rare it is. Precision and recall say how bad the condition is.

`HeldOut` scores conditions on another recording. It is made from a file and returns counts, never a
call, so the refuter cannot be given one by accident. Calls whose state the refuter had are left out.
It judges recorded outcomes. A call on which the condition throws counts against recall.

A refutation is written as [evidence](../evidence/README.md) and checked by running it all again.

Fifteen faults were put by hand into this module and the parts of the replayer, checker and contrast
search that it relies on. The first tests missed four: three in what refuses a condition or a
refutation, one in keeping lists whole. The tests were extended and now catch all 15.

## Limits

- A condition can be right about every call the program makes and still be refuted by an impossible
  input; and it can survive while wrong on inputs that nobody records or creates. The second happened
  in 7 of 36 cases in [our study](../live/CONDITIONS.md).
- Results depend on the seed, the limits and the order of the recording, and on nothing else unless a
  replay runs into the time limit.
- Identity hash codes are not in the boundary catalogue, so a condition can use them.
