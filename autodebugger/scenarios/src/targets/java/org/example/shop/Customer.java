package org.example.shop;

/**
 * A buyer.
 *
 * @param contractPercent negotiated discount that replaces the tier discount; 0 without a contract
 */
public record Customer(String id, Tier tier, int contractPercent) {}
