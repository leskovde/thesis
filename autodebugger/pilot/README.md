# Scripts of the pilot

The protocol is [docs/PILOT.md](../docs/PILOT.md). Python 3 without packages, and bash. Model sessions use the logged-in
command line tools only.

```sh
# from autodebugger/, once everything is committed
./gradlew :cli:installDist :agent:assemble --max-workers=2
cd pilot
./freeze.py  STUDY PILOT CHANGES apps.json T01 T26   # once, before the changes exist; apps.json: see APPS.md
./record.py  STUDY                                   # optional: which listed methods can be checked at all?
./contract.py STUDY                                  # optional: rules for each task
./arms.py    STUDY changes.tsv                       # whatever is missing of these two, then all arms
./truth.py   STUDY                                   # hidden checks, only for changes that all arms have judged
./decides.py STUDY                                   # does the call that a stop shows settle the matter?
./report.py  STUDY [notes.tsv]
```

| File | What it does |
|---|---|
| `freeze.py` | copies tool and inputs into `STUDY` and writes the SHA-256 of everything that decides an answer. The others refuse to run if a file differs, is missing or is new |
| `record.py` | records the unchanged program of each task (seed 9 + task number, 1,000 operations) and compares it with itself. Takes methods without one comparable call off the list; its first lines state the rule |
| `contract.py` | a session per task writes the rules ([instructions](instructions/contract.md)). At most three tries to get the form right, and one remark about a contract that calls every call wrong |
| `arms.py` | refuses unless the table has 30 changes (`--expect 20` for another number) whose commits are the submissions. A, B ([instructions](instructions/review.md)), C, C-throws, D, D-author |
| `decides.py` | a session per call that a stop shows ([instructions](instructions/decides.md)). Unclear ones go into `STUDY/unclear.md` for a person |
| `call_text.py` | such a call as text |
| `truth.py` | exit codes of the hidden checks |
| `report.py` | all tables and the stop rules, from `rows/` only. `python3 -m unittest test_report test_recordings` checks it on rows worked out by hand, and when a task is recorded again |
| `author.sh`, `all-authors.sh` | made the changes |
| `session.sh`, `box.sh` | sandbox and sessions; `box.sh` closes more than the authors' sandbox did |
| `dev/` | `make.py` builds small programs, tasks and changes outside the project; `sandbox-test.py` tries to look out of the sandbox |

## What is in STUDY

- `rows/<key>.json`: one row per result, written at once or not at all. `T01.rules`, `02.A` ... `02.D-author`, `02.truth`,
  `T01.survey`, `methods`, `02.shown.<name>`. Rows about a change name its commit.
  A row that exists is never computed again.
- `s/<key>/`: where a session or a build worked, with its prompts and logs. An interrupted one is kept as
  `<key>.interrupted.<time>` and started again from nothing.
- `judged/<key>/`: recordings, requests and complete answers of the gate. No session can read this.
- `changes.json`: the table that the arms started with. Another one is refused.
- `notes.tsv`: decisions of people, described at the top of `report.py`.
- `given/`, `programs/`: the unchanged programs, and the class paths of all versions.

## Details that matter for reading the results

- **The writer hears about form only.** It gets the message of the compiler, of the recorder for methods that it added, of
  the gate if that ends with an error, and of rules that give no answer on the old program. The rules are tried by comparing
  the old program with itself. If the gate *decides* something there, for example that a contract is toothless, this
  is in the row under `itself`, and the writer is not told.
- The writer is also told, once per method, if a method that it added has no comparable call. This is no try either.
- If no call of a recording is comparable with itself, the task is recorded again, at most three times in all, before a contract is
  judged. Every attempt is in the row under `recordings` and in the report.
- If a contract calls all comparable calls of its method wrong, and there are at least 20, the writer is asked once
  whether it runs the program on inputs of its own. This is no try, and the writer may keep the contract.
- Both sessions about a change see a copy with two commits, "The program" and "The change", without the name of the author.
- D-author has a recording of its own with the same seed, because its rules may name other methods.
- `seconds` is wall time with up to two jobs side by side. The time of rules includes recording and the trial.
  Rules that serve several changes count once per arm in the report.
- `Tokens` adds up new input, cached input and output. Cached input is most of it and is cheap.
- New options of the gate go into `GATE_ARMS` in `arms.py`, new fields of its answer into `summary` in `common.py`.
