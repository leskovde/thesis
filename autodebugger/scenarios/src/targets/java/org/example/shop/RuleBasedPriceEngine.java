package org.example.shop;

import java.util.List;

public final class RuleBasedPriceEngine implements PriceEngine {
  private final List<PriceRule> rules;

  public RuleBasedPriceEngine(List<PriceRule> rules) {
    this.rules = List.copyOf(rules);
  }

  @Override
  public long unitCents(Customer customer, Product product, int quantity) {
    long unit = product.listCents();
    for (PriceRule rule : rules) {
      unit = rule.apply(unit, customer, quantity);
    }
    return unit;
  }
}
