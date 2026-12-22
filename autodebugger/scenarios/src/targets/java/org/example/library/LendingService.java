package org.example.library;

public interface LendingService {
  Loan lend(String copyId, String memberId, Membership membership, String branch)
      throws LendingException;

  Assessment giveBack(String copyId) throws LendingException;
}
