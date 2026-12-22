package org.example.library;

import java.time.LocalDate;

public record Assessment(LocalDate returnedOn, long daysLate, long fineCents) {}
