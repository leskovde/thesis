package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import demo.target.Lambdas;
import java.lang.reflect.Constructor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(300)
class LambdaTest {
  private static final String LAMBDAS = "demo.target.Lambdas";

  /** Replaced by JUnit before each test. */
  @TempDir Path folder = Path.of("");

  /** The lambdas are older than the recorder, and are rebuilt in another JVM: this one. */
  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void aRecordedLambdaCanBeRebuiltOrIsDeclaredOpaque(int version) throws Throwable {
    Path trace = folder.resolve("trace.adbg");
    try (Target target =
        Target.start(Target.java(version), List.of(), folder, "", LAMBDAS, "" + folder)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  RecorderEndToEndTest.patterns(LAMBDAS + "#hold"),
                  new Budgets(20_000, 1_000_000, 100_000)));
      target.ask("go");
      assertEquals(0, session.detach().droppedCalls());
    }
    List<String> rebuilt = new ArrayList<>();
    List<String> opaque = new ArrayList<>();
    for (CallRecord call : RecorderEndToEndTest.calls(RecorderEndToEndTest.read(trace))) {
      String name = View.root(call.before(), 1).text();
      View lambda = View.root(call.before(), 2);
      if (lambda.node() instanceof HeapNode.Opaque) {
        assertFalse(call.isComplete(), name);
        opaque.add(name);
        continue;
      }
      assertTrue(call.isComplete(), () -> name + call.losses());
      HeapNode.Lambda node = (HeapNode.Lambda) lambda.node();
      Object copy = RebuiltLambda.of(node, objects(lambda, node.captured()));
      assertEquals(
          node.interfaces(),
          List.of(copy.getClass().getInterfaces()).stream().map(Class::getName).toList(),
          name);
      View arguments = View.root(call.before(), 3);
      Object[] given = objects(arguments, ((HeapNode.Array) arguments.node()).elements()).toArray();
      assertEquals(View.root(call.before(), 4).text(), Lambdas.call(copy, given), name);
      rebuilt.add(name);
    }
    assertEquals(
        List.of("boxed twice?", "widened?", "one widened?", "new object?", "handle?"), opaque);
    assertEquals(22, rebuilt.size(), rebuilt::toString);
  }

  private static List<@Nullable Object> objects(View holder, List<Value> values) throws Throwable {
    List<@Nullable Object> objects = new ArrayList<>();
    for (Value value : values) {
      objects.add(object(new View(holder.snapshot(), value)));
    }
    return objects;
  }

  /** The few kinds of objects that the program captures or passes. */
  private static Object object(View view) throws Throwable {
    if (view.value() instanceof Value.Primitive primitive) {
      return switch (primitive.type()) {
        case INT -> (int) primitive.bits();
        case LONG -> primitive.bits();
        default -> Double.longBitsToDouble(primitive.bits());
      };
    }
    if (view.node() instanceof HeapNode.Text text) {
      return text.value();
    }
    if (view.node() instanceof HeapNode.Lambda inner) {
      return RebuiltLambda.of(inner, objects(view, inner.captured()));
    }
    switch (view.node().type()) {
      case "java.lang.Integer" -> {
        return (int) view.field("value").bits();
      }
      case "java.lang.Long" -> {
        return view.field("value").bits();
      }
      case LAMBDAS + "$Maker" -> {
        Constructor<?> maker = Class.forName(LAMBDAS + "$Maker").getDeclaredConstructor();
        maker.setAccessible(true);
        return maker.newInstance();
      }
      default -> {
        Constructor<?> maker = Class.forName(LAMBDAS + "$Inner").getDeclaredConstructor(int.class);
        maker.setAccessible(true);
        return maker.newInstance((int) view.field("size").bits());
      }
    }
  }
}
