package campus.delivery;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

final class Database {
  private final String url;

  Database(Path path) throws IOException, SQLException {
    Path absolute = path.toAbsolutePath().normalize();
    Path parent = absolute.getParent();
    if (parent == null) {
      throw new IOException("数据库路径必须包含文件名：" + absolute);
    }
    Files.createDirectories(parent);
    url = "jdbc:sqlite:" + absolute;
    transaction(sql -> {
      for (String statement : resource("/schema.sql").split(";")) {
        if (!statement.isBlank()) {
          sql.exec(statement);
        }
      }
      if (sql.first("SELECT id FROM settings WHERE id = 1") == null) {
        Seed.load(sql, resource("/catalog.json"));
        sql.exec("INSERT INTO settings VALUES (1, 0, 0)");
      }
      return null;
    });
  }

  private Connection connect() throws SQLException {
    Connection connection = DriverManager.getConnection(url);
    try (var statement = connection.createStatement()) {
      statement.execute("PRAGMA foreign_keys = ON");
      statement.execute("PRAGMA busy_timeout = 5000");
      return connection;
    } catch (SQLException exception) {
      try {
        connection.close();
      } catch (SQLException closeError) {
        exception.addSuppressed(closeError);
      }
      throw exception;
    }
  }

  <T> T transaction(Work<T> work) throws SQLException {
    try (Connection connection = connect();
        var transaction = connection.createStatement()) {
      transaction.execute("BEGIN IMMEDIATE");
      try {
        T result = work.run(new Sql(connection));
        transaction.execute("COMMIT");
        return result;
      } catch (SQLException | RuntimeException exception) {
        try {
          transaction.execute("ROLLBACK");
        } catch (SQLException rollbackError) {
          exception.addSuppressed(rollbackError);
        }
        throw exception;
      }
    }
  }

  private static String resource(String name) {
    try (InputStream input = Database.class.getResourceAsStream(name)) {
      if (input == null) {
        throw new IllegalStateException("缺少应用资源 " + name);
      }
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException exception) {
      throw new IllegalStateException("无法读取 " + name, exception);
    }
  }

  @FunctionalInterface
  interface Work<T> {
    T run(Sql sql) throws SQLException;
  }
}
