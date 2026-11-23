package campus.delivery;

import java.sql.SQLException;
import java.util.List;

final class Inventory {
  private Inventory() {}

  static int remaining(Operation op, Sql.Row product, String day) throws SQLException {
    String productId = product.text("id");
    Sql.Row override = op.sql().first(
        "SELECT capacity FROM daily_inventory WHERE product_id = ? AND service_day = ?",
        productId, day);
    long capacity = override == null
        ? product.number(day.equals(op.today()) ? "daily_capacity" : "future_capacity")
        : override.number("capacity");
    return (int) Math.max(0L, capacity - held(op, productId, day));
  }

  private static long held(Operation op, String productId, String day) throws SQLException {
    return op.sql().need("库存",
        """
        SELECT COALESCE(SUM(quantity),0) AS held FROM stock_hold
        WHERE product_id = ? AND service_day = ? AND released = 0
        """, productId, day).number("held");
  }

  static void setAvailable(Operation op, String productId, int available) throws SQLException {
    String day = op.today();
    long capacity = available + held(op, productId, day);
    op.sql().exec(
        """
        INSERT INTO daily_inventory(product_id,service_day,capacity) VALUES (?,?,?)
        ON CONFLICT(product_id,service_day) DO UPDATE SET capacity = excluded.capacity
        """, productId, day, capacity);
  }

  static void check(Operation op, Sql.Row product, int quantity, String day) throws SQLException {
    if (!product.flag("listed")) {
      throw Problem.conflict(product.text("name") + "已下架");
    }
    if (remaining(op, product, day) < quantity) {
      throw Problem.conflict(product.text("name") + "库存不足，请调整订单");
    }
  }

  static void commit(Operation op, String subId, List<Sql.Row> lines, String day)
      throws SQLException {
    for (Sql.Row line : lines) {
      Sql.Row product = Catalog.product(op, line.text("product_id"));
      int quantity = (int) line.number("quantity");
      check(op, product, quantity, day);
      long capacity = product.number(day.equals(op.today()) ? "daily_capacity" : "future_capacity");
      op.sql().exec(
          """
          INSERT INTO daily_inventory(product_id,service_day,capacity) VALUES (?,?,?)
          ON CONFLICT(product_id,service_day) DO NOTHING
          """, product.text("id"), day, capacity);
      op.sql().exec(
          """
          INSERT INTO stock_hold(sub_id,product_id,service_day,quantity) VALUES (?,?,?,?)
          """, subId, product.text("id"), day, quantity);
    }
  }

  static void release(Operation op, String subId) throws SQLException {
    op.sql().exec("UPDATE stock_hold SET released = 1 WHERE sub_id = ? AND released = 0", subId);
  }
}
