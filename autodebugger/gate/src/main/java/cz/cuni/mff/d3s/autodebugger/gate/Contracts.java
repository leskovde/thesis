package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;

public record Contracts(
    List<Contract> before, List<Contract> after, Optional<Permission> permission) {
  public Contracts {
    before = before.stream().distinct().toList();
    after = after.stream().distinct().toList();
  }

  public record Contract(MethodRef target, JavaProperty predicate) {
    public Contract {
      requireFull(predicate);
    }
  }

  public record Permission(MethodRef target, JavaProperty relation, Scope scope) {
    public Permission {
      if (!relation.isRelation())
        throw new IllegalArgumentException(
            "Expected a seven-argument relation for " + relation.method());
    }
  }

  private static void requireFull(JavaProperty property) {
    if (!property
        .method()
        .descriptor()
        .equals("([Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Throwable;[Ljava/lang/Object;)Z"))
      throw new IllegalArgumentException(
          "Expected (Object[] before, Object result, Throwable thrown, Object[] after) for "
              + property.method());
  }
}
