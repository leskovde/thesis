package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;

/** A method whose body reports to the recorder. */
sealed interface Site permits Probe, Site.Crossing, Site.SuperConstructor {
  int id();

  /**
   * The constructors of a class that a probed constructor may call as {@code super(...)} or {@code
   * this(...)}. They are watched only to learn that such a call has thrown.
   */
  record SuperConstructor(int id, String className) implements Site {}

  /** A method of the boundary catalogue; its calls matter only inside a recorded call. */
  record Crossing(int id, MethodRef method, String parameterKinds, char resultKind)
      implements Site {
    static Crossing of(MethodRef method) {
      return new Crossing(
          Bridge.newSite(),
          method,
          ClassOutline.kinds(method.descriptor()),
          ClassOutline.returnKind(method.descriptor()));
    }
  }
}
