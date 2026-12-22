package org.example.library;

import java.time.ZoneId;
import java.util.Map;

/** Where each branch is and how lenient it is. */
public final class Branches {
  /**
   * One branch.
   *
   * @param graceDays days after the due date that cost nothing
   */
  public record Branch(ZoneId zone, int graceDays) {}

  private final Map<String, Branch> byCode;

  public Branches(Map<String, Branch> byCode) {
    this.byCode = Map.copyOf(byCode);
  }

  public Branch of(String code) {
    Branch branch = byCode.get(code);
    if (branch == null) {
      throw new IllegalArgumentException("no such branch: " + code);
    }
    return branch;
  }
}
