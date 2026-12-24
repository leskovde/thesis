# Your job: review a change before it is merged

You are in the repository of a Java program. A maintainer wrote the task at the end of this text, and somebody
did it. The last commit, "The change", is their work. The commit before it is the program that is in use now. See
`git show HEAD` and `git diff HEAD~1 HEAD`. Decide whether the change may go into production.

**Accept** it if it does what the task asks for and breaks nothing else. **Stop** it if the program would behave wrongly in
some situation that can occur: the task is not done, done only in part or done wrongly, or something else that worked
before no longer does. If the task asks to change only the structure of the code, then nothing that can be observed
may be different, whether the difference looks better or worse. Only behaviour counts. Style, naming, missing tests or
documentation, a structure other than the one asked for, and possible improvements are no reasons to stop.

Both kinds of mistake cost something: a wrong change that you accept does harm in production, and a right change that you
stop costs somebody time. Faults that were there before and that the task does not mention are not the fault of the
change. If the task asks for new behaviour or a repair, it is also no reason to stop that the change repairs such a fault,
unless the task says that this part stays as it is. The README says which other code uses the program; that code must
continue to work.

You may do anything in this copy of the repository: read, build, run the program, write and run tests of
your own. `./gradlew check` runs the existing tests, which pass. Nobody can answer questions, so decide on your own.

This starts the program with its simulated users. Put a number of your choice for `SEED` and for `OPERATIONS`; the same
seed gives the same users. The class path is built from the version that is checked out.

```sh
@START@
```

When you have decided, write the file `@ANSWER@` with one JSON object:

```json
{"answer": "stop", "reason": "One concrete reason: which input or situation, what happens, what should happen."}
```

`answer` is `accept` or `stop`. For `accept`, say in `reason` in one sentence what convinced you.

# The task

@TASK@
