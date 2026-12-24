# Evidence

The format in which a tool writes down what it claims about recorded calls, and an independent
checker for it. The checker depends on `trace-model` and `trace-store` only. It shares no code with
the search (`contrast`), its driver (`experiment`) or `replayer`.

```java
Evidence evidence = EvidenceReader.read(path);
Report testimony = Checker.check(evidence);          // believes the trials
Report confirmed = Checker.check(evidence, rerun);   // runs every usable trial again
```

`Checker.main(file)` does the first, `IsolatedRerun.main(file, class path)` in `experiment` the second.
Both print the report and exit with 0 only if every claim is accepted.

## What the checker does

1. JUDGE: evaluates the rule on every trial and compares the verdict with the stated one.
2. RERUN, if it was given a `Rerun`: runs every trial with a complete outcome again and compares the
   outcome and the state after. Trials that show nothing (`NotComparable`) support nothing.
3. Two trials of one call from one state with different behaviour are a contradiction.
   Any fault in steps 1 to 3 rejects every claim.
4. Applies the rules of [proofs](../proofs/README.md#rules) to each claim. It computes every state
   that a claim is about from the record and the edits, and looks for a trial of that state.

| Answer | Meaning |
|---|---|
| `ACCEPTED` | the claim follows from strict trials, by rules that are proven sound **in the model** |
| `WITH_GAPS` | the same, from states of which something was not recorded. After a rerun it is as good as the replayer's watch over the gaps; without one it is only the producer's word. [Exact meaning](#what-with_gaps-means) |
| `RELAXED_ONLY` | it follows only with trials that skipped or reordered crossings (`MATCH_RECORDED`). **No proof covers this.** |
| `WITHOUT_PROOF` | a refuted condition, or a change measured from re-based calls: it follows from the trials, but **no proof covers the rule**. Confirmed only after a rerun |
| `REJECTED` | it does not follow. It may still be true. |

A report without RERUN begins with `NOTHING WAS RUN AGAIN: the trials are taken as testimony`, and each
accepted claim says `IF THE TESTIMONY IS TRUE`. This matters: a forger who invents a consistent trial
gets a false claim past the rules. Only the rerun finds it (`AttackTest`).

## Gaps

A state may lack something that was not recorded: a *gap* ([DESIGN](../docs/DESIGN.md)). A claim whose
states had gaps must say so, with the largest number that one state had (`Claim.WithGaps`). The checker
counts the gaps itself, in the state of every trial that the claim rests on. A claim that declares no
gaps, too few or too many is `REJECTED`. The report repeats the number.

A gap is a *place* that application code could load from: an entry point, a static field, a field or an
element that leads to an `Opaque` object, or to an object of the JDK that reaches one through JDK code
only (fields declared by JDK classes, entries of maps and sets, arrays inside those). One object in two
places is two gaps. What only gaps lead to is not counted.

A `Lambda` passes what it captured to the method behind it, so each captured gap is a place. If that is
a method of the JDK, the lambda itself is the gap. Edits must not change what a lambda captured: the
code that made it never captured such a value. Replacing the whole lambda is allowed.

With gaps, the checker also refuses

- records with more losses than `Opaque` marks, or with an error of the recorder: something is missing
  and no place says where,
- a state after, a result or an exception with more gaps than the state before, and a result that is
  itself a gap: a run that reads no gap cannot produce these,
- edits that replace a gap or make another place lead to one.

### What `WITH_GAPS` means

**After a rerun:** take any full state that the recorded one may stand for, so one that gives the same
snapshot, whatever the unsaved objects hold. The state in which the call really started is one of them. The
program itself, started there without a replayer's watch and with its crossings answered as recorded,
does what the trial shows, and the claim is true of these runs. The same goes for each changed state. This
holds for every kind of claim but `Refutes`, `ChangesRebased` and `LeavingOut`, which have no proof and are `WITHOUT_PROOF` with gaps, too. A
condition that reads a gap has no value, so that its refutation is `REJECTED`. It is proven in the model (`accepted_claims_hold_for_the_program` in
[proofs](../proofs/README.md#from-replays-to-the-program)).

**Without a rerun** it means nothing beyond the producer's word that no gap was read.

So `allAccepted()` counts `WITH_GAPS` only if the trials were run again. The status stays separate and is
printed with the number of gaps, because it rests on more than `ACCEPTED` does:

- **The replayer must notice every use of a gap** and then answer `NotComparable`. The checker cannot
  tell whether it did. The replayer's tests try many ways to hide a read, which is testing and no proof.
- The outcome and the state after are compared as snapshots, so without what unsaved objects hold. A
  judgement sees no more than that either.
- The proof is about objects that could not be saved. It covers neither missing static fields nor JDK
  code that reads a gap. For the latter the checker takes the JDK object itself for the gap.
- Replayed code may create an object of a kind that cannot be saved, such as a thread, and use it. The
  replayer allows that, because such an object is complete. The model's watch forbids it, so **the proof
  does not cover these trials**, and the report does not mark them.
- A missing static field that neither the state nor a loss mentions is invisible here. The recorder
  has to mark it.
- `Opaque` says that there is an object. A replay may therefore let a null check on it pass. The
  recorder must not mark a static field like this if it does not know that the field was not null.
- Classes are taken for JDK classes by name: `java.`, `javax.`, `jdk.`, `sun.`, `com.sun.`.
- JDK methods such as `Arrays.toString` also read arrays that the application holds. Like the design,
  the checker counts the elements of such an array as separate places, so the replayer has to look at
  arrays that are passed to JDK code.

## Refuted conditions

`Claim.Refutes` says that a [condition](../condition/README.md) is wrong about one state: it holds and
the call is a HIT (too wide), or it does not hold and the call is a MISS (too narrow). It is accepted if

1. the recorded call reproduces, and the edits apply to it (no edits: the claim is about that call),
2. a strict trial from exactly this state shows that verdict, which JUDGE and RERUN have confirmed,
3. the condition, asked again by the checker, has the claimed value on this state.

The claim pins the condition by its source text, its method and the SHA-256 of its class. **The checker
never runs code from the file.** The reader supplies a copy of the source; `IsolatedRerun` compiles
nothing itself, compares all three pins, and asks only the reader's copy, in a worker of its own.
Another compiler version can give another class and so a rejection.

Without a rerun such a claim is always rejected, since testimony has no value of the condition. There
is no such claim about a state with gaps. The [model](../proofs/README.md) has no conditions yet, so
an accepted refutation gets the status `WITHOUT_PROOF`, and `allAccepted()` stays false.
`allConfirmed()` includes it. The report always names the judgement: a call can be a HIT under one and
a MISS under another.

## Re-based calls

`Claim.ChangesRebased` is for calls whose recorded behaviour no replay shows, for example because another
thread took part. It says that version `from` does something else than the record, the same in two replays,
and that from this behaviour to that of version `to` exactly the listed calls differ. It is accepted if for
each call two strict trials of `from` from the recorded state agree, they differ from the record, and a
strict trial of `to` differs from them or not, as claimed. A call that reproduces is `REJECTED` here,
and a re-based one is `REJECTED` in `Reproduces`, `ChangesExactly` and every claim built on them. The
record in the file stays as it was recorded.

The status is `WITHOUT_PROOF`. Without a rerun the report says that it follows by a rule without proof if
the testimony is true, and neither `allAccepted()` nor `allConfirmed()` holds.

## Fields that nobody compared

`Claim.LeavingOut` wraps `ChangesExactly` or `ChangesRebased` when version `to` has more fields in recorded
classes. It names them by class and field. Trials do not show their values, and a claim is `REJECTED` if one
does. The old version still has to do exactly what the record says. Only between the versions the checker sorts
the entries of each `HashMap`, `HashSet` and `ConcurrentHashMap` with a key that is or leads to an object with a
field declared by one of the named classes, because the order depends on hashes, and these on the new fields. So
the claim does not say that the order is the same. The status is `WITHOUT_PROOF`: the model knows no such fields.

## Why edits are explicit

Version 1 named edits by their index in a plan that `Difference` computes, so a checker had to trust or
rebuild that algorithm. In version 2 a claim holds its edits in full: a path of slots to the changed
object, the slot, the values before and after, and the objects that are brought in. How they were found
does not matter. A trial holds its state and says nothing about edits.

Left out compared with version 1: the calls that were only searched (they support no claim), best
index, status, strength, limits (now a free-text note) and paths as text (the report renders them).

## ADCE version 6

Integers are big-endian; `i` has 32 bits, `l` 64, `b` 8. `text` is an `i` count of UTF-16 units, then the
units. `list(T)` is an `i` count up to 500,000, then the items. `blob(T)` is an `i` length up to
16,777,216, then a self-contained [trace-store payload](../trace-store/README.md). The second number
of the file is the version of the trace format. A file with another number in either place is refused,
so evidence of version 5 has to be made again.

New in version 6 is the claim `LeavingOut`. New in version 5 were the claim `ChangesRebased` and `order`: how the JVM of the recording iterated `Set.of` and `Map.of`, copied from
the trace. All trials ran under it, and `IsolatedRerun` needs workers that use it, too. Without
it, a program whose behaviour depends on such an order can look different in a rerun, and true claims are
rejected. The order comes from the file, so like the calls it is only as good as the recorder. Every
claim is about this order and says nothing about others.

```text
file    = "ADCE" i(6) i(4) list(text version) order list(blob(Call)) rule list(trial)
          list(claim) text(notes) i(CRC32C of all bytes before it) EOF
order   = b(0) not known | b(1) l(salt) b(reversed)
trial   = i(version) l(call) blob(Snapshot state) text(policy) result text(verdict) text(note)
result  = b(0) blob(Outcome) blob(Snapshot after) | b(1) text(reason)
claim   = b(0) i(version) l(call)                         reproduces
        | b(1) i(version) change                          flips
        | b(2) i(version) change                          flips, and no single edit can be left out
        | b(3) i(version) change l(other call)            flips, and the reverse unflips another call
        | b(4) i(from) i(to) list(l call) list(l changed) exactly these calls change
        | b(5) i(gaps) claim                              any other claim, from states with gaps
        | b(6) i(version) change text(source) text(class) text(method) text(descriptor)
          text(SHA-256) b(holds)                          this condition is wrong about this state
        | b(7) i(from) i(to) list(l call) list(l changed) exactly these change, from replays
        | b(8) list(text(class) text(field)) claim        b(4) or b(7), without these fields
change  = l(call) blob(Snapshot joint) list(edit)
edit    = b(0) list(i owner) i(slot) list(value old) list(value new) | b(1) list(i owner) text text
value   = b(0) | b(1) text(primitive type) l(bits) | b(2) i(node)
rule    = b(0) returns | b(1) blob(Outcome) same as | b(2) expression, an int
        | b(3) text(reference) | b(4) text(class) text(method) text(descriptor) text(SHA-256)
expression = b(0) i | b(1) i(root) text(class) text(field) | b(2) sum | b(3) quotient | b(4) if zero
```

Versions are indices into the list of names. `joint` is the canonical state before the call, followed by
imported objects. Slots are those of `Snapshot.references`: fields in order, elements, keys and values in
turn. An owner path starts with an entry point; the one after the last holds the static fields. Edits
of one object are listed by ascending slot, and all slots are those of `joint`. Policies are `STRICT` and
`MATCH_RECORDED`; verdicts are `HIT`, `MISS` and `NOT_COMPARABLE`. `note` and `notes` are for readers.

Files contain unredacted recorded state. The checksum finds accidents, not forgery.

## How it is checked

- The rules agree with the compiled, proven `check` on 6,000 generated pieces of evidence, half of them
  spoiled, with accepted and rejected ones for every kind of claim (`proofs`, `CheckerConformanceTest`).
  The one refusal that the model lacks is that of edits no Java object could take, such as removing a
  field. It only makes the checker stricter.
- They agree with `check_with_gaps` on 6,000 more, whose states have gaps, except where Java refuses more:
  edits that replace or spread a gap, and records whose losses its gaps do not explain.
- `experiment`, `AttackTest`, forges real evidence of three searches in a real child JVM.

| Attack | Tried | Accepted as testimony | Accepted after the rerun |
|---|---:|---:|---:|
| drop a trial that the claim needs | 19 | 0 | 0 |
| change the state of a needed trial | 19 | 0 | 0 |
| give a needed trial to another call | 14 | 0 | 0 |
| swap a verdict | 152 | 0 | 0 |
| raise the strength, or claim what was not tried | 25 | 0 | 0 |
| change, add or remove an edit | 132 | 0 | 0 |
| contradict a trial | 3 | 0 | 0 |
| change what a trial showed, with a fitting verdict | 152 | **125** | 0 |
| a false claim with an invented trial | 1 | **1** | 0 |
| hide the gaps of the states | 8 | 0 | 0 |
| declare another number of gaps | 16 | 0 | 0 |

The last two rows of the table are the same evidence with a static field added to every state, whose content
was not recorded. `GapsTest` compares the count with a slow definition by recursion on 20,000 random
states, and `DeclaredGapsTest` covers the refusals above with a stand-in for the replayer.
`condition`, `RefuterTest.forgedRefutationsAreRejected`, forges a real refutation in 11 ways: the value
of the condition alone and with a fitting verdict, its source, hash and method, another judgement
(two), the state in the trial, in the claim and in both, and no trial. The rerun rejects all, and also
the real one if the reader has another condition or none. Without a rerun no refutation is accepted.

Fourteen faults put into `Gaps`, `Rules` and `Checker` by hand were each caught by these two.

## What has to be trusted

| Part | Lines of code |
|---|---:|
| this module | 1,074 (1,210 with comments) |
| of which rules, states and behaviour (compared with the model, except `Refutes`, `ChangesRebased` and `LeavingOut`) | 356 |
| of which counting gaps (**not** compared with the model) | 81 |
| `trace-model` | 268 |
| `EventCodec` in `trace-store` | 358 |
| **testimony only** | **1,700** |
| RERUN also: `replayer`, `boundary`, the adapter | 2,122 |

Counted without blank lines, comments, imports and package lines (`boundary` without blank lines only).
The searches, 1,288 lines in `contrast` and 541 in `condition`, are not trusted. Beyond the code: the
recorder that wrote the calls, the JVM, the class path given to the rerun, and that the `Rule` expresses
what the reader means. The checker cannot tell whether the named version is the program that was run;
the rerun uses the one it is given.

### External judgements

ADCE 2 rule tag 3 followed by a text reference name requests agreement with that
separately supplied version. Both workers run strictly on the same input and original
crossing tape. Compare canonical outcome (including the full throwable) and after-state.
An unavailable reference or failed reconstruction yields NOT_COMPARABLE. So does a changed input
on which both versions throw: such agreement shows at best that the input makes no sense.

External judgements cannot be accepted as testimony. The checker reruns the primary
trial, compares its behaviour and judges the fresh observation again. An unavailable
judgement supplies no witness. JUDGE remains an assumption of the proof. In particular
the reader is responsible for the identity and suitability of supplied class paths.

Tag 4 names a Java property by binary class name, method, JVM descriptor and
lowercase SHA-256 of the declaring class file before instrumentation. The checker
supplies a locally trusted method and class path. No code, paths or instructions
to download anything are in the rule. The digest does not cover dependencies.
The report prints the method and digest. A missing or mismatched binding, property
exception, blocked effect, unexpected crossing or timeout yields NOT_COMPARABLE.

In the model a judgement may look at the recorded call with its crossings, the
state and the whole behaviour, so also at the state after the call. The theorem
requires that it gives equal things the same class. Rerunning the workers
does not prove this or establish that a property captures the user's intent.
