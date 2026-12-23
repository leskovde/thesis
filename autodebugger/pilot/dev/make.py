#!/usr/bin/env python3
"""make.py <new directory>: small programs, tasks, checks and changes to try the pilot's scripts on.

Made from the `scenarios`, with the layout and interface of the real material: tasks/give-task.sh,
tasks/hidden/check.sh, tasks/hidden/requested.sh, changes/<NN-TNN-author>/ and changes.tsv.
"""
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROJECT = HERE.parent.parent
SOURCES = PROJECT / "scenarios/src"
APPS = {"T01": "billing", "T02": "shop", "T03": "warehouse", "T04": "billing"}
# The files that a change replaces. `tidy` is made below.
CHANGES = [("01", "T01", "sonnet", "fixed"), ("02", "T01", "haiku", "wrongfix"),
           ("03", "T02", "haiku", "fixed"), ("04", "T02", "sonnet", "wrongfix"),
           ("05", "T03", "sonnet", "fixed"), ("06", "T03", "haiku", "wrongfix"),
           ("07", "T04", "haiku", "tidy"), ("08", "T04", "sonnet", "fixed")]
GRADLE = """plugins { java }
java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
repositories { mavenCentral() }
dependencies {
    compileOnly("org.jspecify:jspecify:1.0.0")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}
tasks.withType<JavaCompile> { options.compilerArgs.addAll(listOf("-Xlint:all,-serial", "-Werror")) }
tasks.test { useJUnitPlatform() }
"""
JOURNAL = """package org.example.support;

/** What the simulated users noticed. */
public final class Journal implements AutoCloseable {
  public Journal(java.nio.file.Path directory) {}

  public void complain(String kind, String detail) {
    System.err.println(kind + " " + detail);
  }

  public void flush() {}

  @Override
  public void close() {}
}
"""


def unwrap(text):
    """Logged.any(<inner>, journal) becomes <inner>."""
    while found := re.search(r"Logged\w+\.\w+\(", text):
        depth, end = 1, found.end()
        while depth:
            depth += {"(": 1, ")": -1}.get(text[end], 0)
            end += 1
        inner = unwrap(text[found.end():end - 1])
        text = text[:found.start()] + re.sub(r",\s*journal\s*$", "", inner) + text[end:]
    return text


def program(app, target):
    """The scenario without its logging wrappers, which are no part of the program."""
    main = target / "src/main/java/org/example"
    shutil.copytree(SOURCES / "targets/java/org/example" / app, main / app)
    shutil.copytree(SOURCES / "targets/java/org/example/support", main / "support")
    (main / "support/Text.java").unlink()
    (main / "support/Journal.java").write_text(JOURNAL)
    for wrapper in (main / app / "sim").glob("Logged*.java"):
        wrapper.unlink()
    workload = next((main / app / "sim").glob("*Workload.java"))
    text = unwrap(workload.read_text())
    assert "Logged" not in text, workload
    workload.write_text(text)
    launcher = main / "support/Launcher.java"
    text = launcher.read_text()
    for other in {"billing", "library", "shop", "warehouse"} - {app}:
        text = re.sub(rf"import org\.example\.{other}\..*\n", "", text)
        text = re.sub(rf' *case "{other}" -> new .*\n', "", text)
    launcher.write_text(text)
    test = target / f"src/test/java/org/example/{app}"
    test.mkdir(parents=True)
    shutil.copy(HERE / f"tests/{app.capitalize()}Test.java", test)
    (target / "build.gradle.kts").write_text(GRADLE)
    (target / "settings.gradle.kts").write_text(f'rootProject.name = "{app}"\n')
    (target / ".gitignore").write_text(".gradle/\nbuild/\n")
    shutil.copytree(PROJECT / "gradle/wrapper", target / "gradle/wrapper")
    shutil.copy(PROJECT / "gradlew", target)


def tidy(repo):
    file = repo / "src/main/java/org/example/billing/VatTotalsCalculator.java"
    text = file.read_text()
    loop = text[text.index("    Map<Integer, Long> netByRate"):text.index("    long net = 0;")]
    text = text.replace(loop, "    Map<Integer, Long> netByRate = netByRate(order);\n")
    method = ("  private static Map<Integer, Long> netByRate(Order order) {\n" + loop
              + "    return netByRate;\n  }\n\n")
    file.write_text(text.replace("  /** What can", method + "  /** What can"))


def git(repo, *arguments):
    identity = ["-c", "user.name=author", "-c", "user.email=author@example.org"]
    return subprocess.run(["git", "-C", repo, *identity, *arguments], check=True,
                          capture_output=True, text=True).stdout.strip()


def script(path, text):
    path.write_text("#!/bin/bash\nset -eu\nhere=$(cd \"$(dirname \"$0\")\" && pwd)\n" + text)
    path.chmod(0o755)


def main():
    root = Path(sys.argv[1]).resolve()
    if PROJECT.parent in [root, *root.parents]:
        sys.exit("outside the project, please")
    tasks, changes = root / "tasks", root / "changes"
    for app in sorted(set(APPS.values())):
        program(app, tasks / "programs" / app)
    shutil.copytree(HERE / "hidden", tasks / "hidden")
    for name in APPS:
        shutil.copy(HERE / f"tasks/{name}.md", tasks)
    (tasks / "apps").write_text("".join(f"{t} {a}\n" for t, a in APPS.items()))
    script(tasks / "give-task.sh", """app=$(grep "^$1 " "$here/apps" | cut -d' ' -f2); mkdir "$2"
cp -R "$here/programs/$app" "$2/$app"; cp "$here/$1.md" "$2/TASK.md"; cd "$2/$app"; git init -q; git add -A
git -c user.name=maintainer -c user.email=maintainer@example.org commit -qm "The program"
""")
    script(tasks / "hidden/check.sh", """out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
cd "$2"; { ./gradlew -q classes && javac -d "$out" -cp build/classes/java/main "$here/$1.java"; } || exit 2
java -cp "$out:build/classes/java/main" "$1" || exit 1
""")
    script(tasks / "hidden/requested.sh", "! git -C \"$2\" diff --quiet HEAD~1 HEAD || exit 1\n")
    changes.mkdir()
    rows = ["number\ttask\tauthor\tstate\ttries\tseconds\tbase\thead\tfiles"]
    for number, task, author, variant in CHANGES:
        work, app = changes / f"{number}-{task}-{author}", APPS[task]
        subprocess.run([tasks / "give-task.sh", task, work], check=True)
        repo = work / app
        base = git(repo, "rev-parse", "HEAD")
        if variant == "tidy":
            tidy(repo)
        else:
            shutil.copytree(SOURCES / variant / f"java/org/example/{app}",
                            repo / f"src/main/java/org/example/{app}", dirs_exist_ok=True)
        git(repo, "add", "-A")
        git(repo, "commit", "-qm", "Submission")
        row = [number, task, author, "done", "1", "1", base, git(repo, "rev-parse", "HEAD"), "1"]
        rows.append("\t".join(row))
        (work / "result.txt").write_text("done\n")
    (root / "changes.tsv").write_text("\n".join(rows) + "\n")


main()
