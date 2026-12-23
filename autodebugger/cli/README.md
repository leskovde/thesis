# Auto-Debugger

Run these commands from `autodebugger/` on JDK 21. The installed distribution includes the local
server and browser assets. The demo generator uses the checkout fixtures from the contrast tests.

```sh
export JAVA_HOME="$HOME/.jenv/versions/21.0.2"
./gradlew :cli:installDist --console=plain
A=cli/build/install/autodebugger/bin/autodebugger
F=$(./gradlew -q :cli:checkoutTrace | sed -n '/checkout\.adbg$/p')
P=contrast/build/libs/contrast-test-fixtures.jar
"$A" calls "$F" --outcome Threw
"$A" show "$F" 0 --json
"$A" replay "$F" --id 0 --classpath "$P"
"$A" explain "$F" 0 --classpath "$P"
"$A" ui "$F" --classpath "$P"
```

Open call 0. The order has an empty array in argument 1 and checkout throws an
`ArrayIndexOutOfBoundsException`. Replay should reproduce it. Choose **Explain** with the ID blank.
One insertion at `arg[1][0]` lets the call return normally. Expand the selected input and compare
it with the original. The result is a behaviour change on this input. It cannot tell you whether
an empty cart should be valid. The fixture also includes three dropped calls and a failed probe
with a deliberately hostile error message. Expand the recording counts to see it as plain text.

## Commands

- `calls` lists 50 rows by default. Page with `--offset` and `--limit` (maximum 500).
  `--method` and `--thread` accept case-insensitive substrings. Thread also accepts its numeric ID.
  Use `--outcome Returned`, `Threw` or `Unfinished`. `--text` searches the call ID, method,
  thread name, caller, outcome and exception type. It does not search the heap.
- `show` prints one record. Object numbers are meaningful only within one snapshot.
- `replay` without `--id` processes the whole trace with one worker. `--json` emits one object
  per line for replay and one document for calls, show or explain. Longs are decimal strings.
- `gate TRACE --old CP --new CP` checks contracts and an optional permission. See the
  [gate instructions](../gate/README.md) for signatures, evidence and limits. Exit 4 means STOP.
  `--strict-recording` also stops on calls that the old version only repeats, but not as recorded.
- `fixcheck TRACE --old CP --new CP` compares both versions under strict replay. Optional
  `--method Class#method`, `--condition Class#method`, `--output FILE` and `--json` are described
  in [fixcheck](../fixcheck/README.md). Use `check FILE --old CP --new CP` to rerun the evidence.
- `explain` seeks a normal return by default. For a wrong return, use `--like ID` to match a
  complete example's return or exception type. This tests that particular outcome, which may be
  wrong for another input. Search considers the first 500 other records of this method in recording
  order. By default it tries the nearest donor within distance 100 and allows 100 strict replays.
  Add `--separate` to search up to 24 donors within the same distance and spend up to 48 trials
  looking for different groups of edits. Both modes use seed 71. Each listed change was tried on
  its own. Apply the edits within one group together. A successful change may be coincidental.
  The checker rules on each flip separately. Search coverage is reported as testimony.
  See [contrast](../contrast/README.md) for fallback edits and checks on a second input.
  `--output PATH` must be a new file. The default is `<trace>.<id>.adce`. Even a negative search
  writes a [portable transcript](../experiment/README.md#portable-evidence).
  The browser runs the search in memory. Use the CLI to keep the evidence.
- `refute` looks for a call that contradicts a [condition](../condition/README.md), a Java predicate
  that is said to tell when calls go wrong. It needs `--condition FILE.java`, `--classpath` and one
  trusted judgement: `--fixed-classpath`, or `--property 'Class#method(descriptor)Z'` with
  `--property-classpath`. METHOD is a part of the name that fits one recorded method. `--held-out` scores
  the condition on another recording. A counterexample is written to `--output` and checked at once.
  It exits with 0 if that check confirms a counterexample, and with 4 if the condition survived or
  is untested. A condition that does not compile or breaks a rule is an invalid argument (2).
- `check` reads an evidence file with the [independent checker](../evidence/README.md). With
  `--classpath` it runs every trial again in a fresh JVM. Without it, the file is only testimony.
  Evidence with an external judgement needs the same judgement options as `refute`, and a refuted
  condition needs your own copy of it as `--condition`. With `--old` and `--new` it checks what `fixcheck`
  wrote, and takes no other option.
- `ui` without a trace opens an empty workspace with a Live tab. `--no-open` only prints a single-use login
  URL. Keep this URL private. Reload the page after login, or restart to get a new URL.
  Stop the server with Ctrl+C. Recordings made in the Live tab
  go to the current folder or to `--recordings DIR`.

Exit codes are 0 for success, 1 for an execution or I/O error, 2 for invalid arguments, 3 for
divergence and 4 for an incomparable replay or a search with no accepted hit. In batches 4 takes
precedence over 3. Check each result for the reason.

## Trust and limits

Keep recordings and evidence private. They can contain credentials and complete application state.
Use a finished trace and keep it unchanged. The index stores summaries and scans the trace for
details. Opening a call near the end can take as long as indexing.

Omit `--classpath` for inspection only. Supply trusted classes and dependencies for replay, plus
each boundary method as a repeatable `--crossing 'package.Class#method()J'`. The tool includes
methods observed in this session. A different input may reach others. The worker runs application
code and is not a general sandbox. See [replayer](../replayer/README.md#isolation-and-effects)
before using it outside the checkout demo.

## Repeat the checks

```sh
./gradlew spotlessApply check --console=plain
node ui/browser-test.mjs "$F" "$P"
LARGE=$(./gradlew -q :cli:checkoutTrace -Pcount=100000 | sed -n '/checkout\.adbg$/p')
node cli/measure.mjs "$LARGE"
```

The optional headless check uses an installed Chrome and Node without packages. Set `CHROME`
to the executable if needed. Screenshots go to `ui/build/screenshots/`.
The listing measurement uses a 96 MiB heap and 50-row pages. Each query has five warm-ups
and 30 measured HTTP requests including JSON parsing. The script reports process RSS before a
requested GC and heap use after it. This is a local smoke measurement on repeated checkout calls.
