package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** Uses a real database engine through JDBC. Answers {@code query N} with a result. */
public final class Database {
  private Database() {}

  static int total(Connection connection, int limit) throws SQLException {
    int total = 0;
    try (PreparedStatement query =
        connection.prepareStatement("select amount from orders where amount < ? order by id")) {
      query.setInt(1, limit);
      try (ResultSet rows = query.executeQuery()) {
        while (rows.next()) {
          total += rows.getInt(1);
        }
      }
    }
    return total;
  }

  private static String everything(Connection connection, int seed) throws SQLException {
    StringBuilder text = new StringBuilder();
    try (Statement statement = connection.createStatement()) {
      statement.execute("create table t" + seed + " (id int primary key, name varchar, v double)");
      for (int i = 0; i < 20; i++) {
        statement.execute(
            "insert into t" + seed + " values (" + i + ", 'n" + i % 4 + "', " + i * 1.5 + ")");
      }
      statement.execute("create index i" + seed + " on t" + seed + " (name)");
      statement.execute(
          "update t"
              + seed
              + " set v = v + 1 where id in (select max(id) from t"
              + seed
              + " group by name)");
      try (ResultSet rows =
          statement.executeQuery(
              "select name, count(*), sum(v), row_number() over (order by name desc) from t"
                  + seed
                  + " where name like 'n%' group by name having sum(v) > 1 order by name")) {
        while (rows.next()) {
          text.append(rows.getString(1)).append(rows.getInt(2)).append(rows.getDouble(3));
          text.append(rows.getLong(4)).append(';');
        }
      }
      try {
        statement.execute("select nonsense from nowhere");
      } catch (SQLException expected) {
        text.append(expected.getSQLState());
      }
      statement.execute("drop table t" + seed);
    }
    return text.toString();
  }

  public static void main(String[] args) throws Exception {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:shop")) {
      try (Statement statement = connection.createStatement()) {
        statement.execute("create table orders (id int, amount int)");
        statement.execute("insert into orders values (1, 10), (2, 20), (3, 300)");
      }
      total(connection, 0);
      System.out.println("ready");
      for (String line = input.readLine(); line != null; line = input.readLine()) {
        int number = Integer.parseInt(line.substring("query ".length()));
        System.out.println(total(connection, number) + " " + everything(connection, 1));
      }
    }
  }
}
