package cz.cuni.mff.d3s.autodebugger.experiment;

/** A condition broke a rule that every condition has to keep, so nothing is said about it. */
public final class RefusedCondition extends IllegalArgumentException {
  private static final long serialVersionUID = 1;

  public RefusedCondition(String reason) {
    super("The condition is refused: " + reason);
  }
}
