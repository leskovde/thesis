# Scripts of the pilot

The protocol is [docs/PILOT.md](../docs/PILOT.md). Python 3 without packages, and bash. Model sessions use the logged-in
command line tools only.

```sh
# from autodebugger/, once everything is committed
./gradlew :cli:installDist :agent:assemble --max-workers=2
cd pilot
./freeze.py  STUDY PILOT CHANGES changes.tsv apps.json   # apps.json: see APPS.md
./record.py  STUDY T01                                   # optional: what is a recording of this program worth?
./arms.py    STUDY                                       # contracts, then all arms; 3 = interrupted, start it again
./truth.py   STUDY                                       # hidden checks, only for changes that all arms have judged
./report.py  STUDY [notes.tsv]
```

| File | What it does |
|---|---|
| `freeze.py` | copies tool and inputs into `STUDY` and writes the SHA-256 of everything that decides an answer. The others refuse to run if a file differs, is missing or is new |
| `record.py` | records the unchanged program: seed 9 + task number, 1,000 operations |
| `contract.py` | a session per task writes the rules ([instructions](instructions/contract.md)). At most three tries to get the form right |
| `arms.py` | A, B ([instructions](instructions/review.md)), C, C-throws, D, D-author |
| `truth.py` | exit codes of the hidden checks |
| `report.py` | all tables and the stop rules, from `rows/` only. `python3 -m unittest test_report` checks it on rows worked out by hand |
| `author.sh`, `all-authors.sh` | made the changes |
| `session.sh`, `box.sh` | sandbox and sessions; `box.sh` closes more than the authors' sandbox did |
| `dev/` | `make.py` builds small programs, tasks and changes outside the project; `sandbox-test.py` tries to look out of the sandbox |

## What is in STUDY

- `rows/<key>.json`: one row per result, written at once or not at all. `T01.rules`, `02.A` ... `02.D-author`, `02.truth`.
  A row that exists is never computed again.
- `s/<key>/`: where a session or a build worked, with its prompts and logs. An interrupted one is kept as
  `<key>.interrupted.<time>` and started again from nothing.
- `judged/<key>/`: recordings, requests and complete answers of the gate. No session can read this.
- `given/`, `programs/`: the unchanged programs, and the class paths of all versions.

## Details that matter for reading the results

- **The writer hears about form only.** It gets the message of the compiler, of the recorder for methods that it added, and
  of the gate if that ends with an error. The rules are tried by comparing the old program with itself. If the gate
  *decides* something there, for example that a contract is toothless, this is in the row under `itself`, and the
  writer is not told.
- Both sessions about a change see a copy with two commits, "The program" and "The change", without the name of the author.
- D-author has a recording of its own with the same seed, because its rules may name other methods.
- `seconds` is wall time with up to two jobs side by side. The time of rules includes recording and the trial.
  Rules that serve several changes count once per arm in the report.
- `Tokens` adds up new input, cached input and output. Cached input is most of it and is cheap.
- New options of the gate go into `GATE_ARMS` in `arms.py`, new fields of its answer into `summary` in `common.py`.
