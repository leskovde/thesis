# Standalone GUI

A page served by `server` on this machine only. It uses no frameworks, no build step and no network.

```
./gradlew :cli:installDist
cli/build/install/autodebugger/bin/autodebugger ui session.adbg --classpath app.jar
cli/build/install/autodebugger/bin/autodebugger ui --recordings ~/recordings   # record first
```

| Screen | Shows |
| --- | --- |
| Calls | Every recorded call, filters, and what the recording missed |
| Call | State before and after, outside calls, replay, and the search for an explanation |
| Compare | What differs between two calls, at entry and at exit |
| Live | Choose a running program and its methods, record, finish, and open the recording. No restart |

`--classpath` turns on replay and explanation. Both run recorded code, so use them only with code you trust.

On a call, select **Find separate contrasts** before **Explain** to search beyond the first
change. The option starts unchecked. Read each trial as a group of edits that worked together.
The list shows each independent ruling and the search limit. Even an accepted change can be
a coincidence.

## Rules

- Recorded strings enter the page only as text nodes (`tree.js`). Never use `innerHTML`.
- Always show dropped calls, failed probes and declared losses. A gap must not look like "nothing happened".
- Say what the experiment showed and no more. The wording lives in `statusText` and `strengthText` in `app.js`.

There is no browser test in the Gradle build. `:live:test` drives the same HTTP interface against a running
program. `cli/measure.mjs` checks results and times queries on a
100,000-call trace.

See the [checkout walkthrough](../cli/README.md) for a runnable example and the optional
`node ui/browser-test.mjs` check with installed Chrome. It exercises keyboard controls,
filtering, comparison, replay, explanation, missing recorder, shared and cyclic objects,
and hostile fields in light and dark modes.
