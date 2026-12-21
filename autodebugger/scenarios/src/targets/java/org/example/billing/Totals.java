package org.example.billing;

/** The amounts printed at the bottom of an invoice, in hellers (hundredths of a crown). */
public record Totals(long netHellers, long vatHellers, long roundingHellers, long payableHellers) {}
