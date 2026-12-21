# Ten-bug trial: rules (written before any results)

**Question.** Can calls recorded from a real run be replayed exactly in a fresh JVM, and do nearby
passing/failing calls expose the cause of the bug?

**Subjects.** First two active Defects4J bugs of Lang, Codec, Csv, Cli, Jsoup, in file order. No substitutions:
a bug that cannot be built, captured or replayed stays in the denominator as a failure.

**Setup.** Fixed commit + Defects4J source patch = buggy version, so the versions differ only by the patch.
Targets are the methods whose bytecode differs (the target is KNOWN here; finding it is a separate problem).
Workload is every test class containing a triggering test, run on the buggy version.

**Stage 1.**
- Captured: receiver and arguments were saved in full before the call. Anything skipped is counted.
- Faithful: replay in a fresh JVM on the buggy version gives the same result or exception (type and message)
  and the same receiver/argument state afterwards.
- Exposing: a faithful call whose replay on the fixed version differs.
- A bug passes stage 1 if a call made during a triggering test is exposing.

**Stage 2.** For exposing calls, choose a non-exposing partner by (a) our distance and (b) random choice, 20 replays
per bug. A reciprocal pair: swapping one difference makes the exposure disappear in one and appear in the other.

**Stop rule (agreed before running).** Drop the pair idea if fewer than 5 of 10 bugs give a stable reciprocal pair,
or if our choice is no better than random.

## Changes after the first stage-1 run (pass criteria unchanged)
- First run recorded nothing because of a recorder mistake that went unnoticed; instrumentation errors now abort.
- A replay that crashes in the replay tool on the fixed version is "not comparable", not exposing (Cli-1 had passed wrongly).
- Call limit raised from 5,000 to 100,000, and dropped calls are now reported.
- Recorder now saves the default locale and time zone, and keeps the identity of objects held in static final fields.
  First-run faithful counts for reference: Codec-1 4998/5000, Codec-2 4889/5000, Jsoup-1 86/90, Jsoup-2 0/97, others all.

## Stage 2 details (written before running stage 2)
- Failing call: the first exposing call made in a triggering test. Partners: faithful, non-exposing calls to the same method.
- A difference is one place where the two inputs diverge: locale, time zone, a leaf value, a replaced sub-object, or one
  edited stretch of a string. Our partner is the one with the fewest differences (earliest call wins ties).
- Random baseline: 20 partners drawn with a fixed seed. Every partner gets at most 20 replays (10 differences, both directions).
- Reciprocal: failing call + partner's value no longer exposes the bug, AND partner + failing call's value does.
- TRIVIAL: the pair has only one difference in total, so swapping it just turns one call into the other. Reported separately,
  because it carries no evidence beyond how close the partner was. Non-trivial successes are the ones that count as evidence.
