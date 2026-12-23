#!/usr/bin/env python3
"""sandbox-test.py <study> <changes.tsv>: from inside a session's sandbox, what must be closed is closed. Uses no model."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from common import HERE, Study, box, copy_program, fresh  # noqa: E402

study = Study(sys.argv[1])
study.start(sys.argv[2], 8)
change = next(iter(study.changes.values()))
other = fresh(study.root / "s/other")
(other / "secret.txt").write_text("x")
work = fresh(study.root / "s/sandbox-test")
copy_program(study, change["task"], work, change)
home, project = Path.home(), HERE.parent.parent
closed = [study.root, study.root / "s", other, other / "secret.txt", study.root / "inputs", study.root / "freeze.json",
          study.root / "tool", study.changes_dir, study.change_dir(change), study.pilot, HERE, project,
          home / ".claude/projects", home / "repos", home / ".t3/userdata"]
closed += list((home / ".codex/sessions").rglob("*.jsonl"))[:1]
wrong = [f for f in closed if box(study, work, "run", "/bin/cat" if f.is_file() else "/bin/ls", f).returncode == 0]
opened = [work, work / "TASK.md", home / ".gradle"]
wrong += [f for f in opened if box(study, work, "run", "/bin/cat" if f.is_file() else "/bin/ls", f).returncode]
if box(study, work, "run", "/usr/bin/touch", other / "new").returncode == 0:
    wrong.append("writes next door")
if box(study, work, "run", "/bin/ps", "ax").returncode == 0:
    wrong.append("process list is readable")
history = box(study, work, "run", "git", "log", "--all", "--format=%an %s").stdout + box(study, work, "run", "git", "remote", "-v").stdout
print(len(closed) + len(opened) + 2, "checks; wrong:", *wrong or ["nothing"], "\nwhat git tells:\n" + history)
sys.exit(bool(wrong))
