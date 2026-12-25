# Constructed-fault sensitivity study · Arm B

All **35 registered reviews returned stop decisions**. Arm B stopped **26/26 core wrong patches**
for the equal-task recall estimate and **83/83 (100%)** for the descriptive patch-weighted estimate.
The weighted estimate assigns each core decision the number of wrong patches for its task. The two
missing-answer bounds coincide with their point estimates. The wrong-only sample provides no Arm B
false-positive estimate. [Registered protocol](SENSITIVITY.md)

## Paired decisions and D witness support

| Core cases | B stops | B accepts | B missing | Total |
| --- | ---: | ---: | ---: | ---: |
| D behavioral flag | 6 | 0 | 0 | 6 |
| D has no behavioral flag | 20 | 0 | 0 | 20 |
| D binary stop | 24 | 0 | 0 | 24 |
| D binary acceptance | 2 | 0 | 0 | 2 |

The first two rows pair B with ordinary D behavioral flags. The last two pair B with D's binary
verdict. D's 24 binary stops comprise six behavioral flags and 18 stops with technical objections only.

| Wrong patches | B stops | B accepts | B missing | Total |
| --- | ---: | ---: | ---: | ---: |
| Ordinary D behavioral flags | 15 | 0 | 0 | 15 |
| D flags with fault-specific witness support | 11 | 0 | 0 | 11 |

The 15 flagged cases include six core cases and all nine extra cases. Within the witness-supported
subset, five are core cases and six are extra cases. The bounds for B accepts are 0 to 0 in both rows.
The prior constructed witness audit supports the specified D faults. This comparison records B's
binary decisions, and coincident stops may concern different faults. [Constructed witness audit](SENSITIVITY-WITNESS-AUDIT.md)

## Execution and cost

| Selection | Uncached input tokens | Cached input tokens | Output tokens | Total tokens |
| --- | ---: | ---: | ---: | ---: |
| Core | 225,990 | 3,281,106 | 36,405 | 3,543,501 |
| Extra | 78,223 | 1,060,185 | 11,574 | 1,149,982 |
| Total | 304,213 | 4,341,291 | 47,979 | 4,693,483 |

There were 35 completed model turns, each in a distinct session, and 28.4 minutes
of total attempt time. The first launcher attempt aborted before starting a model turn because Node
could not inspect its redirected log descriptors in the sandbox. The launcher was repaired to route
output through pipes, and the case was rerun in a fresh sandbox. All 35 answers arrived on the first
prompt of their successful sessions. The ChatGPT subscription CLI supplied token counts and no
per-review dollar amount.

The frozen prompt, retry procedure and Astra model arguments came from pilot commit `0e513722`.
The installed Codex CLI was `0.180.0`. The pilot freeze records `0.179.0`. Each review used
GPT-6.3 Astra at medium effort, a fresh private Codex home and a two-commit repository with verified
frozen trees. Isolation probes denied access to the benchmark, pilot, study outputs and other session
logs. The runner used temporary scratch space for each review and preserved its evidence under `B/`.

Study manifest SHA-256 `c4c4cbdeb5ab538cc38aa9445e111413bd27ac0c6bbdb1eeedd849d54c48f268`.

## Reproduction and verification

From the repository root, use the existing study workspace and ChatGPT subscription login.

```sh
python3 -B autodebugger/sensitivity/arm_b/runner.py "$HOME/.t3/worktrees/sensitivity-study" verify
python3 -B autodebugger/sensitivity/arm_b/runner.py "$HOME/.t3/worktrees/sensitivity-study" run
python3 -B autodebugger/sensitivity/arm_b/runner.py "$HOME/.t3/worktrees/sensitivity-study" report
```

`verify` checks isolation, subscription login and an offline Gradle build without a model call.
`run` resumes from the first unfinished case. A repeat run after completion launched zero new reviews.
The archived answer files, distinct session IDs, completed-turn usage, frozen selection and D row hashes
were reconciled with the report. The 16 sensitivity and witness-audit Python tests and the Auto-Debugger
Gradle gate passed. [Runner](../sensitivity/arm_b/runner.py)

## Case ledger

| Task | Case | Selection | B decision | D flag | D supported |
| --- | --- | --- | --- | --- | --- |
| T01 | S105 | core | stop | yes | yes |
| T02 | S021 | core | stop | yes | yes |
| T03 | S059 | core | stop | yes | yes |
| T04 | S023 | core | stop | yes | yes |
| T05 | S042 | core | stop | no | — |
| T06 | S101 | core | stop | no | — |
| T07 | S005 | core | stop | no | — |
| T08 | S032 | core | stop | no | — |
| T09 | S079 | core | stop | no | — |
| T10 | S088 | core | stop | no | — |
| T11 | S041 | core | stop | no | — |
| T12 | S031 | core | stop | yes | yes |
| T13 | S066 | core | stop | no | — |
| T14 | S072 | core | stop | yes | — |
| T15 | S002 | core | stop | no | — |
| T16 | S035 | core | stop | no | — |
| T17 | S010 | core | stop | no | — |
| T18 | S028 | core | stop | no | — |
| T19 | S027 | core | stop | no | — |
| T20 | S096 | core | stop | no | — |
| T21 | S109 | core | stop | no | — |
| T22 | S046 | core | stop | no | — |
| T23 | S003 | core | stop | no | — |
| T24 | S004 | core | stop | no | — |
| T25 | S092 | core | stop | no | — |
| T26 | S065 | core | stop | no | — |
| T14 | S017 | extra | stop | yes | — |
| T03 | S036 | extra | stop | yes | yes |
| T04 | S039 | extra | stop | yes | — |
| T02 | S045 | extra | stop | yes | yes |
| T04 | S055 | extra | stop | yes | yes |
| T12 | S067 | extra | stop | yes | yes |
| T04 | S075 | extra | stop | yes | yes |
| T24 | S082 | extra | stop | yes | yes |
| T01 | S103 | extra | stop | yes | — |
