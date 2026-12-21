package org.example.library;

import java.time.LocalDate;

/** A copy that is out; {@code dueOn} is a day in the lending branch's calendar. */
public record Loan(
    String copyId, String memberId, String branch, Membership membership, LocalDate dueOn) {}
