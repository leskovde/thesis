# Pilot: does the gate make agents' changes safer?

Protocol, written on 2026-12-22 before any task, change or result existed. Later edits go into the section
"Deviations" with a date and a reason; nothing above it is rewritten.

**Question.** Agents change a running Java program. Which way of accepting their changes lets the fewest wrong
ones through, without stopping right ones or asking a person all the time?

The purpose is better software, not a win for our tool. A negative result is reported like a positive one.

## Material

- **Programs:** the four scenario applications, each as a repository of its own, with an ordinary visible test
  suite and lint. The stories, fixes and wrong fixes of `scenarios` are not in there.
- **30 changes:** 8 bug fixes (each of the four known bugs, by two authors), 12 features or changed rules, 10
  refactorings. A task is written as a maintainer would write it. No faults are planted, and no author is asked
  to make mistakes.
- **Authors:** three models of different strength take the tasks in rotation, 10 each. The two fixes of one bug
  come from different models. An author sees the repository and its task, and may build and test. Its first
  submission that builds and passes the visible tests counts. After three failed tries the task is recorded
  as not done.

## Truth

- A person who does not build the gate would be best. Here a separate agent, which is told nothing about the
  gate, writes the tasks **and hidden acceptance checks before any change exists**. The checks compute the
  expected results independently. For refactorings they say that nothing observable changes.
- **Wrong** means that a hidden check fails. Failures caused by an ambiguous task are listed one by one and
  shown to the user, who decides without knowing which arm said what.
- The checks stay on their own branch. Whoever builds the gate does not see tasks, checks or changes until
  the gate is frozen at a commit.

## Arms

All arms judge the same 30 changes and answer *accept*, or *stop* with one concrete reason.

| Arm | What it uses |
|---|---|
| A. Tests and lint | the visible checks of the repository |
| B. Reviewer | a strong model with the task, the change, the repository, and the right to write and run its own tests |
| C. Contract, generated calls | the contract of arm D, checked on generated calls (the idea of Kiro and Poracle) |
| D. Gate | the contract, checked on recorded calls of the running program |

- **The contract comes from someone else.** An agent that explains its own change repeats its own
  misunderstanding, and then change and contract agree. So the contract that says what may change is written
  by a second agent that sees the task and the old code, but not the change. It is the same model as in arm B.
  As a comparison, D is also run with the contract of the change's author.
- C and D differ only in where the calls come from. B and D get the same model, and both report tokens and time.
- Recordings use seeds 10 and up. Seeds 1 to 3 are used up; 4 and 5 belong to the study of conditions.
- A call that cannot be compared, was not recorded faithfully or was dropped is never evidence for *accept*.

## Measures

1. Wrong changes accepted.
2. Right changes stopped.
3. Questions to a person: how many, and whether the call that is shown decides the matter.
4. Tokens and time. Calls recorded, dropped and not comparable, per program.

Raw rows are published with every number. The main run happens once, from a frozen commit.

## What ends it

- **Drop the gate** if D stops more than half of the right changes.
- **Drop the gate** if B accepts no more wrong changes than D and stops no more right ones.
- **Drop recorded calls** if C does as well as D on both.
- **No verdict** on the last two if fewer than 5 of the 30 changes are wrong. Then, and only then, 30 more tasks
  are written by the same rules and given to the weakest of the three authors, and both sets are reported.

30 changes to programs that we wrote cannot support a general claim. The pilot decides whether to build the
real study, on software that others wrote.

## Order

1. Repositories with visible tests, tasks and hidden checks, committed.
2. Changes by the three authors, committed. Independent of 3.
3. The gate, developed on examples of its own. Freeze.
4. Contracts, recordings, the four arms. Once.

## Deviations

**2026-12-22, evening.** Clarified after the policy was modelled in Bend. The tasks were being written at
that time; nobody working on the gate, the coordinator included, had seen a task, and no change existed.

1. "Never evidence for *accept*" was ambiguous. It means: a call that is not comparable, not faithful, dropped
   or not judged makes arms C and D **stop**. Reason: leaving it out would hide exactly the calls we cannot check.
2. The second agent writes a *permission* (which old behaviour may become which new one, everything else equal)
   and, where it sees fit, contracts. Where this protocol says "the contract", it means both.
3. A changed method that ran in no replay makes C and D stop.
4. **The ratchet is not measured.** The changes are single ones, and the programs start without contracts, so
   there is nothing to weaken. What we say about it rests on the proofs only.
5. Besides the results of D as a whole, we report how often each reason stopped a change, so that a reader can
   see which rule costs what.
6. **The pilot programs do not contain our logging wrappers.** In `scenarios`, wrappers that log the true results
   sit between a service and its collaborators and hold an open file. A replay that reaches one is not
   comparable: 44 of 64 replayed calls of the shop's `quote` and all 63 of the warehouse's `prepare`. They are
   measuring equipment and not part of the programs, so the task writer was told to leave them out. **This
   helps arm D**, and the limit behind it is real: a program whose services hold open files or sockets of
   their own, and use them in the call, cannot be judged by the gate today. The full study has to report how
   common that is.
7. **The coordinator saw fragments of two tasks (T10, billing; T16, warehouse), 2026-12-22, about 19:30.**
   A status list of the running agents showed the text of a command of the task writer. It held a few lines
   of the solutions and of a check for these two tasks. No agent that builds the gate saw them, and
   the coordinator passes nothing on. From here on the coordinator writes no gate code, contract or permission,
   and gives no briefs based on a task. Results are reported with and without these two tasks. The status
   list is not used again while the pilot runs. (A process list showed the same command once more, minutes later.)
8. **Arm C runs in two variants, 2026-12-22, about 19:50.** No change existed yet. Its calls are made by editing at
   most five recorded example calls per method, and it gets as many calls as arm D. The first version of the
   generator, following the coordinator's brief, left out every input on which the old program throws. Then C can
   never see an error whose symptom is an exception, and D can. So C is run once without and once with
   such inputs. **Both are reported, and what ends the pilot is decided with the variant that does better.**
   Dropped calls and other faults of the recording count against D only, because C does not use those calls.
   If fewer calls than planned can be generated, that is reported apart from the other reasons to stop. The
   coordinator had seen the fragments in item 7 when writing this; the reason given here is a property of the
   generator and holds for any program.
9. **How the changes are made, fixed on 2026-12-23 before the first one.** The authors are GPT-6.3 Astra, Claude
   Sonnet 5.6 and Claude Haiku 5.5, all at medium effort. The changes are numbered 1 to 30: first the four bugs,
   each twice, then T05 to T26. The authors take turns in this order. The scripts are in `pilot/`. Each
   author is a separate session without notes, settings or web access. A sandbox denies it this project and the
   hidden checks, and a trial on a toy program confirmed that. If a run is interrupted from outside, for example
   by a usage limit, it starts again from nothing and does not count as a try.
10. **A refactoring that also repairs a fault counts as wrong**, because the task asks that nothing observable
    changes. The task writer asked for this to be settled beforehand. The rule suits a gate that compares old
    and new behaviour. So changes that are wrong for this reason alone are also counted separately.
11. The tasks, the hidden checks and their reference solutions were written by Claude Opus 5.6, which is also the
    model of arm B and of the contracts. It is therefore not one of the authors. The task writer had seen
    titles of commits of the main project, which name a gate and recorded calls. A second model compares each
    task with its check before the first change, and the frozen list of files has the SHA-256 `fc6cb9f2…8e6e`.
12. **The hidden checks are made stronger before the first change, 2026-12-23.** The second model (GPT-6.2 Sol)
    found a problem with 25 of the 26 tasks: nearly all checks would miss some likely wrong solution, two texts
    were unclear and two checks too strict. The task writer judges each finding, changes tasks and checks where
    it agrees, and freezes them again, so the SHA-256 in item 11 is replaced. The coordinator knows only the
    numbers of the tasks and the kinds of problem.
13. **Frozen again, 2026-12-23.** The new list has the SHA-256
    `0c2d44ec01f39f0def5a97a88cc18c1a386b0c6e21ad86504ef4a5cf13497771`: 28 right and 83 wrong reference
    solutions, 137 runs as expected according to the task writer. One of its own reference solutions had been
    wrong. A third model (Claude Opus 5.5) looks at the findings that the task writer rejected and at the
    changed checks. The first change is made only after that; if this look changes the set, the new hash is
    added here. A second script reports whether a change did everything else that its text asks for. That does
    not decide between right and wrong, and is reported next to the results.
14. GPT-6.3 Astra cannot be used until 2026-12-28 (usage limit). The plan of item 9 stays: the other two
    authors make their 20 changes, and Astra makes its 10 when it is available. Nobody who builds the gate looks
    at a change before the gate is frozen.
15. **Calls that other threads disturbed, 2026-12-23, before any change existed.** Found in our own shop with seed 1:
    in 16 of 64 recorded calls another thread filled the shared price cache during the call. A replay of the call
    alone cannot give the recorded state, so the call was "not faithful", and by item 1 one such call stops every
    change. Any server that shares state between threads has such calls. New rule for D: if the old version,
    replayed twice on the recorded input, gives the same behaviour both times without touching a gap, that
    behaviour replaces the recorded one as the baseline, as arm C has always done it. Such calls are marked and
    counted. They say what both versions do on an input that really occurred, and nothing about the recorded
    run. A call that reads a gap, meets an unknown crossing or gives two different replays still stops.
    **This helps D.** So we also report how D would have decided under the old rule.
16. **The tasks are cleared, 2026-12-23.** The third model agrees with every finding that the task writer had
    rejected, found nothing in the hidden checks that must change, and tried its own right and wrong solutions
    for six tasks. The set and its hash stay as in item 13. For a refactoring, a hidden check alone also passes an
    author who did nothing. We count that as right for the gate, because nothing got worse, and report it as not
    done. The sandbox also hides the changes of the other authors. The 20 changes of Sonnet and Haiku start now.
17. **The 20 changes of Sonnet and Haiku exist since 2026-12-23, 05:13**, each from the first try. Their commits
    are in `pilot/changes.tsv`. In a first run a usage limit interrupted 19 authors before they had submitted
    anything; those started again from nothing, as item 9 says. No hidden check has been run on a change, and
    nobody who works on the gate has looked at one.
18. **How the arms run, fixed on 2026-12-23 before any arm ran and before any hidden check ran on a change.**
    - *Recording.* The unchanged program is recorded once per task, with 1,000 operations of its simulated users
      and seed 9 + number of the task (T01: 10, T26: 35). Both changes of one bug use the same recording.
    - *Methods.* Recorded are the public methods of the program's services that its simulated users call. An agent
      that sees only the programs lists them once per program. The writer of the contracts may add methods
      of the old code for its task, as a person who can attach to a running program would. C and D use the same.
    - *Contract writer.* Claude Opus 5.6, medium effort, a new session per task, in the sandbox of the authors. It
      sees the task, the old code and the instructions of the gate, and not that a change exists. It is told that a
      permission alone cannot demand a repair. If its rules do not compile or the gate refuses their form, it gets
      the message back, at most three tries; after that C and D stop with the reason "no contract".
      One result per task serves both authors of a bug.
    - *Arm B.* The same model and effort, a new session per change, with the task, the repository and the change. It
      may write and run tests, and answers accept or stop with one concrete reason. It is not told about the gate.
    - *Arm D with the contract of the author.* The author's model gets its own change and the same instructions.
    - *C* runs with 5 examples and generator seed 1, without and with inputs that make the old program throw (item 8).
    - *D* runs with calls re-based as in item 15, and reports the decision under the strict rule.
    - No arm sees the result of another one or of a hidden check. Hidden checks run last.
    - A crash of our own tools counts as a stop of that arm, with the reason "tool failure", and is not repaired
      after the freeze. An interruption from outside (usage limit, machine) is repeated from nothing.
19. **Item 15 also covers what an unread lambda captured, 2026-12-23**, before any arm ran. In the shop with seed 1,
    5 of 64 calls replayed as recorded except for values that another thread had changed inside a lambda that the
    call never used. The checker refuses such a comparison. They are the same kind of disturbed call, so they get
    the replayed behaviour as the baseline under the same conditions, and are counted with the others.
    **A limit of re-basing:** the gate cannot tell why a call differs from its recording. If somebody names the
    wrong old version, or uses a recording of an earlier one, such calls are re-based too, as long as two replays
    agree. In the pilot the scripts choose the old version. For use outside, a recording has to say which code it
    was made with.
20. **Decisions after a trial of the scripts, 2026-12-23**, before any arm ran on a change of the pilot. The trial used
    8 changes to our own billing, shop and warehouse programs, which are not part of the pilot.
    - *Added fields.* A correct change added a field to a recorded class, and then no call was comparable. Old
      recordings cannot know the value of such a field. New rule for C and D: a call is compared as long as the
      new version does not read an added field of a recorded object before writing it. If it reads one, the
      call stops as "unknown". Added fields are listed in the answer, and their values are not compared, because
      the old version has nothing to compare them with. A fault that shows only in such a value is therefore invisible
      without a contract. **This helps C and D.**
    - *Code that the compiler generates for a record* (accessors, `equals`, `hashCode`, `toString`) no longer has to be
      executed when only the list of components changed. A changed method that somebody wrote still has to be.
    - *Methods that cannot be checked.* The program is recorded and compared with itself before the contracts are
      written. A listed method of which no call is comparable is taken off the list for all tasks of that program,
      and named in the results. A user would see the same on the first day. If a change touches the code of such a
      method and nothing else runs it, C and D still stop with "never executed". Methods with some calls that are not
      comparable stay, and those calls stop the change. **This helps D.**
    - *Warm-up.* The recorder attaches after 64 operations, as to a server that is already running.
    - *Contracts* judge the call they are given. They must not run the program on inputs of their own. The instructions
      say so, and a contract that calls every comparable call of its method wrong in the old program, with at least 20 such
      calls, is sent back once with this remark. If the writer keeps it, it stays.
    - *What the writer hears* also includes rules that give no answer on the old program, with the message. It does not
      hear which calls the gate would stop.
    - *Listed methods without calls* are ignored and named. A rule for a method without calls still stops.
    - *D with the contract of the author* uses its own recording with the same seed, since its rules may add methods.
    - *Freeze.* Gate, scripts, instructions and list of methods are frozen once. The table of changes is not part of that
      hash; each change is bound by its own commit. Contracts and recordings may be made after the freeze. **The arms
      run only when all 30 changes exist**, so that nobody knows a result while changes are still being made.
      If GPT-6.3 Astra is not available by 2026-12-30, the arms run on the 20 changes and this is reported.
    - *Arm B* is told how to start the program with its simulated users.
    - *Does the shown call decide the matter?* A session of Claude Opus 5.6 judges each stop that shows a call. It sees the
      task, the change and the call, but not the arm or the hidden result. The author of the thesis settles what it
      calls unclear.
    - *Technical stops.* A stop only because nothing could be compared counts as a stop, but the main table
      also shows how many wrong changes were stopped because of a difference or a broken contract.
    - *The instructions for the contract writer* were written by somebody who knew the gate and the faults of our own
      programs. The task writer, who knows the pilot tasks, checks them for hints before the freeze.
21. **The task writer read the instructions of the contract writer and of arm B, 2026-12-23**, before the freeze. It found
    no rule that gives away a solution, and suggested neutral words where an example or a warning came close to the
    programs. It also found three places where a fair reviewer in arm B could be counted as wrong only because the hidden checks judge
    behaviour. All suggestions are taken over. The task writer now knows how the arms work. If a task or a
    hidden check ever has to change, somebody else does it, or the change is reported here.
    **A feature or a bug fix that also repairs a fault which its task does not mention** counts as right if the hidden check
    passes it. If the gate stops it, that is a wrong stop, and counts against the gate. Such cases are also counted
    separately. (For refactorings, item 10 stays.)
22. **The list of methods exists, 2026-12-23**: an agent that saw only the four programs, without tasks, listed billing 4, library 2,
    shop 3, warehouse 3 methods (SHA-256 of the file `b4fb1c7a2154c008848ae8f4cf9723ea688a897098b8132bfe25cdca97f31d7d`). The users of the shop send HTTP requests,
    so there it lists the public service methods behind these requests. Getters that the users call are listed too.
    One listed method of the warehouse is not called within 1,064 operations. It has not been tried whether each
    method can be recorded; item 20 says what happens if not.
23. **Further decisions about the scripts, 2026-12-23**, before the freeze.
    - *Recording again.* In a trial with our own shop, 2 of 7 recordings of the unchanged program had no comparable call. The
      cause is being looked for first. If no call of a recording is comparable with itself, the task is recorded
      again, at most three recordings in all, before any contract is judged. Each attempt is noted and reported. A user would do the same,
      but **this helps D**.
    - A method stays on the list if at least one of its calls is comparable, counted over all tasks of its program.
    - The contract writer is told if a method that it added has no comparable call.
    - The instructions say that a permission should cover every input for which the task changes the behaviour, not only inputs that the
      users happened to use. Otherwise arm C, which also tries other inputs, would be stopped wrongly.
    - If several arms show the same call for a change, it is judged once.
24. **Output to files and sockets, 2026-12-23.** In our own shop, 40 of 64 calls write to a log file and could not be
    replayed. A stand-in for such writers is being built, which also compares what two versions write. It is used in
    C and D if it is merged and checked before the freeze. **This helps C and D.** The reason was our own shop; nobody who
    works on it knows whether the pilot programs do this.
25. **Judge and contract-writer model switched to GPT-6.3 Astra, 2026-12-24**, before the freeze and before any arm ran.
    Claude hit its weekly usage limit until 2026-12-28 17:00, while Codex (GPT-6.3 Astra) is available. To avoid stalling
    the pilot, Arm B, the contract writer for C and D, and the shown-call judge (`decides.py`) use **GPT-6.3 Astra**
    (medium effort) instead of Claude Opus 5.6. Because GPT-6.3 Astra is also one of the three change authors (10 of the
    30 changes), results are reported both overall and split by author (Astra's 10 changes vs. Sonnet and Haiku's 20
    changes) so any same-model effect is visible. `D-author` for Sonnet and Haiku changes waits until Claude is available.
26. **Display formatter fix and re-freeze, 2026-12-24**, during the initial method survey (`T01.survey` of the unchanged
    program) and before any arm judged a change. `pilot/call_text.py` assumed an `ArrayList`'s `elementData` node was
    always an `Array` snapshot node and raised `KeyError: 'elements'` when it was omitted/opaque. Fixed to fall back to
    normal field rendering, added a regression test, and re-froze the study directory with no change to the gate.
27. **Sandbox fix for Codex session resume, 2026-12-24**, during contract writing (`T04.rules` retry 2) and before any
    B/C/D arm judged a change. `pilot/box.sh` denied reading every file in `~/.codex/sessions` on every try, which
    blocked `codex exec resume` from reading its own `try1` rollout file. Fixed `box.sh` to allow only the session's
    own rollout file (matching `$log/session`), keeping all other Codex sessions denied, and updated `freeze.json`
    for `scripts/box.sh` with no change to the gate.
28. **The 30-task Haiku extension is skipped, 2026-12-25**, after the pilot. With only 1 wrong change out of 30,
    the last two comparisons have no verdict. Rule 1 ("Drop the gate" if D stops more than half of the right changes)
    already fired decisively. D stopped 24 of 29 right changes overall (82.8%) and 23 of 26 completed right changes
    (88.5%). This closes the extension rule for the frozen gate. The frozen pilot artifact is preserved untouched
    at commit `0e513722`, with freeze manifest SHA-256
    `b97a12cc592db7644ade02c0a80d45f9838d2de4bba34d9bb6694e14a3e97c87`.
