# Your job: write rules that a tool can check

You are in the repository of a Java program. The task that a maintainer wrote for it is at the end of this text.
**Do not do the task, and do not change the program.** Write down, as small Java methods, what must be true of
the program once the task is done, and what may become different. A tool applies your rules to the program and
either lets it pass or stops it. Nobody can answer questions, so decide on your own what the task means.

Good rules let every correct solution pass, also one that you would have written differently, and stop every
wrong one. Both kinds of mistake cost something: a rule that is too strict stops good work, a rule that is too
loose lets faults into production. If the task leaves something open, leave it open in the rules.

## What the tool does

The tool has watched the program as it is now (the *old program*) while simulated users worked with it. For
some methods it kept every call: the arguments and the object the method was called on, as they were before the
call; what the method returned or threw; and the state of the same objects after the call. Private fields
belong to that state. So does everything that can be reached from these objects.

It then runs each of these calls again on another version of the program (the *new program*), starting from the
same recorded state, and compares. For each call:

- **Nothing is different.** Fine, as long as your contracts hold.
- **Something is different**: the result, the exception, or any state afterwards. This stops the program
  unless a permission of yours allows it for this very call.

You write two kinds of rules, *contracts* and *permissions*.

## Contracts: what must hold

A contract is a condition on one method. It is checked on **every** kept call of that method in the new program,
also on calls that behave as before.

```java
public static boolean name(Object[] before, Object result, Throwable thrown, Object[] after)
```

- `before[0]` is the object the method was called on (null for a static method), `before[1]`, `before[2]`, ... are the
  arguments. They are real objects of the program's classes, as they were before the call.
- `result` is what the method returned: boxed if primitive, null if it is `void` or threw.
- `thrown` is what it threw, or null.
- `after` holds the same objects as `before`, as they were after the call.

Return true if the call is right, false if it is wrong. Demand only what the task asks for. The tool compares everything
else with the old program by itself.

## Permissions: what may change

A permission belongs to one method and says which old behaviour may become which new one. It is asked **only about
calls that behave differently**.

```java
public static boolean name(Object[] before, Object oldResult, Throwable oldThrown, Object[] oldAfter,
                           Object result, Throwable thrown, Object[] after)
```

Return true if this change is one that the task asks for or clearly leaves open. Check both sides: that this is
a call whose behaviour had to change, and that the new behaviour is the right one.

Cover every input for which the task changes the behaviour, not only inputs that the simulated users happen to use. The tool may
also try other inputs, and a difference that you do not allow there stops a correct solution. Such cases cost nothing if they do
not occur.

Each permission also lists the places where the difference may be. Everything else has to stay equal, and the tool
checks that by itself.

| Place | Meaning |
|---|---|
| `outcome/return` | the whole returned value |
| `outcome/return.color` | one field of it; `.a.b` goes deeper, `[0]` is an element of an array |
| `outcome/throw` | the content of an exception, of the same type as before |
| `outcome` | anything about the outcome, also a return where there was an exception, or the reverse |
| `after/receiver`, `after/receiver.field` | the object the method was called on, or one of its fields, private ones included |
| `after/arg[0]`, `after/arg[0].field` | the first argument |
| `after/static[package.Class::field]` | a static field |

Name the narrowest places that cover the change. A field inside an object that is also reachable in another way
cannot be named on its own; then name the object that holds it.

## Rules of the game

1. **A permission alone cannot demand anything.** It is not asked about a call that stays as it was. If the task
   asks for a repair and the program still does the wrong thing, only a contract notices.
2. **At most one permission per method.** If several kinds of change are allowed for one method, one permission
   has to say yes to each of them.
3. **Every kept method answers for itself.** If a kept method calls another one whose result changes, its own result
   or state may change too, and then it needs a permission of its own.
4. If nothing observable may change, write no permission. The tool then demands equal behaviour on all kept
   calls. A contract is not needed for that.
5. A rule that throws, takes longer than some seconds or reads a part of an object that could not be kept (an open
   file, a thread) gives no answer. No answer stops the program. Check types with `instanceof`; `result`
   and `thrown` can be null.
6. A rule has to be able to say no. The tool alters kept results a little and stops if a new contract accepts all of
   them, or if a permission accepts everything within its places.
7. A contract or permission for a method that was never called stops the program.
8. Work out expected values in the rules from the inputs, the text of the task and the README. A rule that asks the program
   for the right answer agrees with any fault in it.
9. **A contract judges the call that it is given.** It must not run the program on inputs of its own, for example create
   a service and call it. Such a rule says the same about every call. Reading values of the given objects is fine.
10. A call is judged alone. You see the state before and after this call, not the calls before it.
11. Rules keep nothing in static fields but constants: numbers, strings, enums, and `List.of(...)` or records of these.
   A rule that reads any other static field, for example an array or a map, gives no answer. The same holds for
   the clock, random numbers and files.
12. A contract needs kept calls that it could call wrong. If the simulated users never reach the case that a contract is about,
   the tool stops every program. Leave such a contract out, and do not add a method for a case that they never reach. This is not
   so for the permission of a kept method. It should cover all inputs for which the task changes that method.

13. An added instance field on a recorded object is unknown until the call writes it. Reading it before then stops
   replay. The tool lists added fields and leaves their values out of the comparison. A removed, renamed, retyped or
   moved field stops replay if it makes the recorded layout incompatible. Changed methods must run, except when
   the compiler regenerates record accessors, `equals`, `hashCode` or `toString` solely because the components change.

## Methods

These methods are kept already:

@METHODS@

You may add others of the old program, if a rule needs them or if a fault would be easier to see there. Name the
class that contains the code, not an interface. Add only methods that the simulated users reach. Avoid methods that
depend on threads, file reads or socket reads. For supported file and socket writers, replay keeps writes in memory
and compares them between the old and new programs.

## An example

A bus company has `bus.Fleet#sign(Bus)`, which returns a `Sign(String text, String color)`. The task: "Electric buses
should get a green sign. They get the white one of ordinary buses now."

```java
package rules;

import bus.Sign;
import bus.Bus;

public final class Signs {
  private Signs() {}

  /** Contract: electric buses get green. */
  public static boolean green(Object[] before, Object result, Throwable thrown, Object[] after) {
    return !((Bus) before[1]).electric() || result instanceof Sign b && b.color().equals("GREEN");
  }

  /** Permission: only for electric buses, and only from white to green. */
  public static boolean whiteToGreen(
      Object[] before, Object oldResult, Throwable oldThrown, Object[] oldAfter,
      Object result, Throwable thrown, Object[] after) {
    return ((Bus) before[1]).electric()
        && oldResult instanceof Sign old && old.color().equals("WHITE")
        && result instanceof Sign b && b.color().equals("GREEN");
  }
}
```

```json
{
  "methods": ["bus.Fleet#sign"],
  "contracts": ["bus.Fleet#sign=rules.Signs#green"],
  "permissions": [
    {"method": "bus.Fleet#sign", "relation": "rules.Signs#whiteToGreen", "allow": ["outcome/return.color"]}
  ]
}
```

Without the contract, a program that still gives electric buses white signs would pass. Without the permission, the repaired
program would be stopped. The text of the sign is not in `allow`, so the tool stops a program that changes it.

## What to hand in

Put these files into the directory `@RULES@`, which is outside the repository:

- one or more `.java` files in the package `rules`, with public classes and public static methods. They are compiled for
  Java 21 against the classes of the old program, without other libraries.
- `rules.json` as in the example. All three lists have to be there and may be empty. `methods` lists only the methods
  you add. For an overloaded method write the descriptor too: `bus.Fleet#sign(Lbus/Bus;)Lbus/Sign;`.

You may build and run the program, and compile your rules against it to see that they are valid Java.

@ADDITION@# The task

@TASK@
