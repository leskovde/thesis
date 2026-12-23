# What must be known about each program

`freeze.py` takes a JSON file with one entry per program, named like its directory. An example is
[dev/apps.json](dev/apps.json).

| Field | Meaning |
|---|---|
| `main` | class with the main method that starts the program with its simulated users |
| `arguments` | its arguments. `{seed}`, `{operations}` and `{directory}` (an empty one) are filled in |
| `options` | options of the JVM: time zone, language, heap. The recorder keeps finished calls in at most 1/16 of the heap and drops the rest, so give it 1 GB |
| `methods` | the methods recorded for every task, as `package.Class#method`; name the class with the code, not an interface. Methods that turn out not to be comparable are taken off by `record.py` |
| `control`, `warm_up` | if the program takes commands on standard input: `ready`, the start of the line it prints when it can take them; `run`, the command for `{n}` operations; `done`, the start of the answer; `stop`. The recorder attaches after `warm_up` operations. Arm B gets the same command, with `SEED` for the seed |

Without `control` the recorder is loaded when the program starts. Then the first calls load classes, which a
replay does not repeat, and such a call stops every change. In our shop **no** call was comparable that way.
