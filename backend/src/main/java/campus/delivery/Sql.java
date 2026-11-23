package campus.delivery;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Sql {
  private final Connection connection;

  Sql(Connection connection) {
    this.connection = connection;
  }

  int exec(String statement, Object... values) throws SQLException {
    try (PreparedStatement query = prepare(statement, values)) {
      return query.executeUpdate();
    }
  }

  List<Row> rows(String statement, Object... values) throws SQLException {
    try (PreparedStatement query = prepare(statement, values);
        ResultSet results = query.executeQuery()) {
      List<Row> rows = new ArrayList<>();
      var metadata = results.getMetaData();
      while (results.next()) {
        Map<String, Object> valuesByColumn = new LinkedHashMap<>();
        for (int column = 1; column <= metadata.getColumnCount(); column++) {
          valuesByColumn.put(metadata.getColumnLabel(column), results.getObject(column));
        }
        rows.add(new Row(valuesByColumn));
      }
      return rows;
    }
  }

  Row first(String statement, Object... values) throws SQLException {
    List<Row> valuesFound = rows(statement, values);
    return valuesFound.isEmpty() ? null : valuesFound.get(0);
  }

  Row need(String label, String statement, Object... values) throws SQLException {
    Row row = first(statement, values);
    if (row == null) {
      throw Problem.missing(label);
    }
    return row;
  }

  private PreparedStatement prepare(String statement, Object[] values) throws SQLException {
    PreparedStatement query = connection.prepareStatement(statement);
    try {
      for (int index = 0; index < values.length; index++) {
        query.setObject(index + 1, values[index]);
      }
      return query;
    } catch (SQLException exception) {
      try {
        query.close();
      } catch (SQLException closeError) {
        exception.addSuppressed(closeError);
      }
      throw exception;
    }
  }

  record Row(Map<String, Object> fields) {
    String text(String key) {
      Object value = fields.get(key);
      return value == null ? null : value.toString();
    }

    long number(String key) {
      return ((Number) fields.get(key)).longValue();
    }

    boolean flag(String key) {
      return number(key) != 0;
    }

    Object get(String key) {
      return fields.get(key);
    }

    Map<String, Object> output(String... booleanKeys) {
      Map<String, Object> copy = new LinkedHashMap<>(fields);
      for (String key : booleanKeys) {
        copy.put(key, flag(key));
      }
      return copy;
    }
  }
}
