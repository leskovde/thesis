# Check a change against a recording

From `autodebugger/` on JDK 21, run `./gradlew :cli:installDist`. Supply trusted application
classes and dependencies. Keep both the recording and the resulting evidence private.

```sh
A=cli/build/install/autodebugger/bin/autodebugger
"$A" fixcheck orders.adbg --old app.jar:checks.jar --new fixed:app.jar \
  --method 'shop.Billing#totals' --condition 'checks.Cash#affected' \
  --output orders.adce --json
"$A" check orders.adce --old app.jar:checks.jar --new fixed:app.jar
```

Use the platform class path separator. The first entry wins, so a directory of replacement
classes goes before the original JAR. Omit `--method` to check every method. Repeat it to
select several, with a JVM descriptor to select an overload. The output path must be new.
The default is `<trace>.fixcheck.adce`. JSON contains one report, the file path and the IDs
of unexplained changes. Longs, including call IDs, are decimal strings.

Each version gets its own worker, with fresh application classes per call. Replay uses strict
crossings throughout. A changed, added, reordered or unused crossing makes the call UNKNOWN.
The workers use the JDK catalogue and methods seen crossing in the recording. The isolation
and coverage limits of the [replayer](../replayer/README.md) apply. A method outside that
boundary can go undetected.

* UNFAITHFUL means the old version produced a different outcome or state from its recording.
  This takes precedence over a problem running the new version.
* The new version is compared with the replay of the old one, not with the recording. So a change of
  what an unread lambda captured counts, and so does another unsaved object in the place of one. The
  replayer lists [what stays invisible](../replayer/README.md#two-versions).
* Fields that the new version added to recorded classes are not compared. The report lists them in
  `added`: class, field, and the number of compared calls with such an object in the outcome or the state
  after. A call that reads one on a recorded object is UNKNOWN. Where the hash of a key may depend on one, the
  order of a `HashMap`, `HashSet` or `ConcurrentHashMap` is not compared either. See
  [the replayer](../replayer/README.md#fields-that-another-version-added).
* UNKNOWN means a comparison failed, including a reading of a gap. Reasons name the version.
* UNCHANGED and CHANGED require two comparable executions and a faithful old version. We
  compare the outcome, then the state at exit, including recorded static fields and aliases.
  The first difference uses the contrast module's graph edits. Reference numbers in that
  difference belong to the joint graph of those two snapshots.

## Condition

A condition describes the calls expected to change. Put a single static boolean method of
that name on the **old** class path. It takes the original method's arguments in order. For
example, `static boolean affected(Order order)` can inspect the lines and payment type.
The full JavaProperty signature `(Object[] before, Object result, Throwable thrown, Object[] after)`
can inspect the receiver and named static values too. It receives null for result and thrown
and an empty array for after. The condition runs in a separate worker with no crossing answers.
The SHA-256 digest pins the declaring class. Its dependencies must also be trusted and kept fixed.
Reading a gap, throwing an exception or failing to evaluate gives no answer. Untouched gaps are allowed.

Every changed call needs a true answer. Without a condition all changes are unexplained.
The four counts show comparable calls only. A condition that holds on an unchanged call is
visible but does not by itself block the change. The no-answer count covers all selected records.
A condition agreeing with a patch does not prove that either one is correct.

The command returns 0 for a nonempty check with no unexplained changes or uncertainty.
It returns 3 for unexplained changes. Exit 4 takes precedence for unknown or unfaithful calls,
no answer from a requested condition, dropped calls, failed probes, incomplete sessions or
no matching calls. Drop counts cover selected methods and any unattributed losses in the footer.

Every call that the old version does not reproduce is unfaithful. Only the
[gate](../gate/README.md#calls-that-the-old-version-does-not-repeat) may ask `FixCheck` to compare such a
call from what two replays of the old version show.

The recording does not say what a call wrote. If the old version writes, it is therefore replayed a second time
in another JVM. If the two differ, such as in a time stamp that nobody recorded, the call is UNKNOWN.

## Evidence

The existing ADCE writer stores the selected records and two strict trials for each comparable
call. The checker verifies a single `ChangesExactly` claim over precisely these IDs, wrapped in
`WithGaps` when needed. The internal `Returns` rule labels trials and does not decide which
calls changed. The checker compares both returned and thrown outcomes and the state at exit.
Calls with added fields get a claim of their own, `LeavingOut`, which names these fields and has no proof.
If no pair qualifies, there is no claim. The checker and replayer must both support each
reported comparison. There is one exception: if a call changed only in which unsaved object is where,
the row says CHANGED and the evidence claims nothing about the call, because trials do not tell unsaved
objects apart. The same holds for a call that changed only in what it
[wrote to a file or socket](../replayer/README.md#outputs-that-the-state-before-holds). The notes count such calls. Differences in their handling of JDK iteration order can yield UNKNOWN.

Without class paths the checker takes the observations as testimony. Use both paths to rerun
the trials, especially for untouched gaps. The claim does **not** certify selection, drops,
timings, the condition or the exit status. These remain report data. The module retains the
selected records and trials in memory and is subject to the ADCE list limit of 500,000 entries.

## Reproduce the billing check

```sh
./gradlew :fixcheck:test -PfixcheckStudy=true --max-workers=2 --console=plain
```

The test warms the seed-1 process with 64 orders, attaches to the running calculator, then
submits 2,400 more orders. Malformed orders never reach the calculator. The default test
uses 160 orders after warm-up. The oracle matches inputs and recorded results against the
caller's journal, then uses decimal arithmetic to recompute the invoice for every version.
It checks each call ID, changed field, condition answer, returned amount and the checked claim.
A payment complaint depends only on the amount due. A changed invoice may also differ in
its net, VAT or rounding adjustment.

The study writes the trace, three ADCE files and tab-separated call reports under a new
directory in `fixcheck/build/reports/fixcheck/`. Add `--rerun` immediately after
`:fixcheck:test` to collect another run with the same seed instead of using Gradle's cache.
Times include reading the trace, starting workers, replaying both versions, running the
condition and building the claim. The study also prints the time including evidence writing
and a separate time for reading the result and checking it as testimony.
