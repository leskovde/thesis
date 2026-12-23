package cz.cuni.mff.d3s.autodebugger.agent.capture;

import java.lang.instrument.Instrumentation;
import java.util.Map;
import java.util.Set;

/** Prepares for {@link Memory}, whose own initialiser already needs the access given here. */
public final class MemoryAccess {
  private MemoryAccess() {}

  /** Lets the recorder's module, and nothing else, reach the JDK internals it needs. */
  public static void open(Instrumentation instrumentation) {
    Set<Module> us = Set.of(MemoryAccess.class.getModule());
    instrumentation.redefineModule(
        Object.class.getModule(),
        Set.of(),
        Map.of("jdk.internal.access", us, "jdk.internal.misc", us, "jdk.internal.reflect", us),
        Map.of("java.lang", us),
        Set.of(),
        Map.of());
  }
}
