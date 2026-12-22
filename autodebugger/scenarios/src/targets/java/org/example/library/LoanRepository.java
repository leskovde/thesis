package org.example.library;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;

/** Loans and returns in a relational database. One connection per operation. */
public final class LoanRepository implements AutoCloseable {
  private final String url;
  private final Connection keepsMemoryDatabaseOpen;

  public LoanRepository(String url) throws SQLException {
    this.url = url;
    this.keepsMemoryDatabaseOpen = DriverManager.getConnection(url);
    try (Statement statement = keepsMemoryDatabaseOpen.createStatement()) {
      statement.execute(
          "create table loan(copy_id varchar primary key, member_id varchar not null,"
              + " branch varchar not null, membership varchar not null, due_on date not null)");
      statement.execute(
          "create table returned(copy_id varchar not null, member_id varchar not null,"
              + " fine_cents bigint not null, created_at timestamp not null)");
    }
  }

  public void add(Loan loan) throws RepositoryException {
    try (Connection connection = DriverManager.getConnection(url);
        PreparedStatement insert =
            connection.prepareStatement("insert into loan values (?, ?, ?, ?, ?)")) {
      insert.setString(1, loan.copyId());
      insert.setString(2, loan.memberId());
      insert.setString(3, loan.branch());
      insert.setString(4, loan.membership().name());
      insert.setObject(5, loan.dueOn());
      insert.executeUpdate();
    } catch (SQLException e) {
      throw new RepositoryException("cannot store loan of " + loan.copyId(), e);
    }
  }

  public Loan find(String copyId) throws RepositoryException {
    try (Connection connection = DriverManager.getConnection(url);
        PreparedStatement select =
            connection.prepareStatement(
                "select member_id, branch, membership, due_on from loan where copy_id = ?")) {
      select.setString(1, copyId);
      try (ResultSet row = select.executeQuery()) {
        if (!row.next()) {
          throw new RepositoryException(copyId + " is not on loan");
        }
        return new Loan(
            copyId,
            row.getString(1),
            row.getString(2),
            Membership.valueOf(row.getString(3)),
            row.getObject(4, LocalDate.class));
      }
    } catch (SQLException e) {
      throw new RepositoryException("cannot read loan of " + copyId, e);
    }
  }

  /** Ends the loan and books the fine in one transaction. */
  public void close(Loan loan, long fineCents) throws RepositoryException {
    try (Connection connection = DriverManager.getConnection(url);
        PreparedStatement delete =
            connection.prepareStatement("delete from loan where copy_id = ?");
        PreparedStatement insert =
            connection.prepareStatement("insert into returned values (?, ?, ?, ?)")) {
      connection.setAutoCommit(false);
      delete.setString(1, loan.copyId());
      delete.executeUpdate();
      insert.setString(1, loan.copyId());
      insert.setString(2, loan.memberId());
      insert.setLong(3, fineCents);
      insert.setTimestamp(4, Timestamp.from(Instant.now()));
      insert.executeUpdate();
      connection.commit();
    } catch (SQLException e) {
      throw new RepositoryException("cannot close loan of " + loan.copyId(), e);
    }
  }

  @Override
  public void close() throws SQLException {
    keepsMemoryDatabaseOpen.close();
  }
}
