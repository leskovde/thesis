# Rules for everyone working here

Read `docs/DESIGN.md` first and use its vocabulary.

## Gate

    export JAVA_HOME=$HOME/.jenv/versions/21.0.2
    ./gradlew spotlessApply check --console=plain

Must pass before every commit: Error Prone, NullAway and all javac lints are errors, formatting is
checked, tests run. Do not weaken it. A `@SuppressWarnings` needs a comment saying why it is safe.

## Scope

- Work only in the module(s) you were given. New modules need only a folder with `build.gradle.kts`.
- Do not change `trace-model`, the root build or `gradle/libs.versions.toml`. If you must, make it one
  separate, minimal commit and mention it in your report.
- Commit locally in small steps. **Never push**, never contact outside services with project details.

## Tests

- Prefer end-to-end tests with real JVMs and real programs over unit tests with mocks.
- Use jqwik properties for laws. Do not write tests for getters or to raise coverage.
- For each important check, break the code on purpose once and confirm that the check fails.
- No sleeps for synchronisation, no tests that depend on order or on the network.

## Code

- Java 17 language level, records and sealed types, no Lombok. Small classes, honest names.
- Comments explain why, briefly. No commented-out code, no speculative options.

## Machine

- 8 cores, 16 GB, about 7 GB disk free, shared with other agents: no large downloads, no Docker.
- `timeout` does not exist; use `perl -e 'alarm 120; exec @ARGV' cmd`.
- Never initialise git submodules: one of them is the whole LLVM repository.
- Never delete anything outside your own checkout. Guard variables: `rm -rf "${DIR:?}"`.
- Stop the processes you started.

## Report

End with: what works and how you checked it (commands, numbers), what does not work, what you did not
check, and any design decision others need to know. Never describe an unrun check as passed.
