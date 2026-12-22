package org.example.library;

import java.time.Instant;

public interface FineCalculator {
  Assessment assess(Loan loan, Instant returnedAt);
}
