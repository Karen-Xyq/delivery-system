package campus.delivery;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;

final class RefundStockVerification {
  private static final String CUSTOMER = "C0001";
  private static final String MERCHANT = "M0001";
  private static final String ADMIN = "A0001";

  private record Scenario(String sub, String refund) {}
  private record Snapshot(String refundStatus, String subStatus, long quantity, long released,
      long taskValid, String reason, long events) {}

  public static void main(String[] args) throws Exception {
    Database db = new Database(Path.of(args[0]));
    Clock clock = Clock.fixed(Instant.parse("2026-12-05T04:00:00Z"), ZoneOffset.UTC);
    DeliveryApplication app = new DeliveryApplication(db, clock);
    String address = (String) action(app, CUSTOMER, "address", "name", "Test Customer",
        "phone", "13800005562", "detail", "Test Dormitory");
    Scenario succeeds = createException(app, db, address, "success");
    Scenario fails = createException(app, db, address, "failure");

    Snapshot beforeSuccess = check(db, succeeds, "PENDING", "EXCEPTION", 0, 1);
    Snapshot beforeFailure = check(db, fails, "PENDING", "EXCEPTION", 0, 1);
    System.out.println("PASS 1: both before refund: " + beforeSuccess + " / " + beforeFailure);

    action(app, ADMIN, "refund", "refund", succeeds.refund(), "reason", "Successful refund");
    Snapshot afterSuccess = check(db, succeeds, "SUCCESS", "CANCELLED", 1, 0);
    equal(beforeFailure, snapshot(db, fails), "other suborder");
    System.out.println("PASS 2: after successful refund: " + afterSuccess
        + "; the other suborder was unchanged");

    action(app, ADMIN, "refund", "refund", fails.refund(), "reason", "Simulated refund failure",
        "failure", true);
    Snapshot afterFailure = check(db, fails, "FAILED", "EXCEPTION", 0, 1);
    System.out.println("PASS 3: after failed refund: " + afterFailure);

    equal(succeeds.refund(), action(app, ADMIN, "refund", "refund", succeeds.refund(),
        "reason", "Duplicate should not replace the original reason", "failure", true),
        "duplicate refund ID");
    equal(afterSuccess, snapshot(db, succeeds), "duplicate refund snapshot");
    System.out.println("PASS 4: replay returned the same refund ID with unchanged snapshot.");

    db.transaction(sql -> {
      sql.exec("""
          CREATE TRIGGER force_cancel_failure
          BEFORE UPDATE OF status ON shop_order
          WHEN OLD.status='EXCEPTION' AND NEW.status='CANCELLED'
          BEGIN
            SELECT RAISE(ABORT, 'forced cancellation failure');
          END
          """);
      return null;
    });
    try {
      action(app, ADMIN, "refund", "refund", fails.refund(), "reason", "Verify rollback");
      throw new AssertionError("Expected cancellation write to fail");
    } catch (SQLException expected) {
      if (!expected.getMessage().contains("forced cancellation failure")) {
        throw expected;
      }
    }
    equal(afterFailure, snapshot(db, fails), "transaction rollback snapshot");
    db.transaction(sql -> {
      sql.exec("DROP TRIGGER force_cancel_failure");
      return null;
    });
    System.out.println("PASS 5: forced cancellation write failure rolled back refund, hold and task.");
  }

  private static Scenario createException(DeliveryApplication app, Database db, String address,
      String key) throws SQLException {
    action(app, CUSTOMER, "cart", "id", "p1", "qty", 2);
    String order = (String) action(app, CUSTOMER, "create", "request", key,
        "mode", "delivery", "address", address);
    action(app, CUSTOMER, "pay", "id", order);
    String sub = db.transaction(sql -> sql.need("suborder",
        "SELECT id FROM shop_order WHERE order_id=?", order).text("id"));
    action(app, MERCHANT, "accept", "id", order, "sub", sub);
    action(app, MERCHANT, "ready", "id", order, "sub", sub);
    Sql.Row task = db.transaction(sql -> sql.need("delivery task",
        "SELECT id,rider FROM delivery_task WHERE sub_id=? AND valid=1", sub));
    action(app, task.text("rider"), "take", "task", task.text("id"));
    action(app, task.text("rider"), "exception", "task", task.text("id"),
        "reason", "Test delivery exception");
    String refund = (String) action(app, ADMIN, "resolve", "id", order, "sub", sub,
        "next", "refund", "reason", "Test refund request");
    return new Scenario(sub, refund);
  }

  private static Object action(DeliveryApplication app, String actor, String name, Object... params)
      throws SQLException {
    return app.action(actor, name, new Params(Json.object(params))).get("result");
  }

  private static Snapshot snapshot(Database db, Scenario scenario) throws SQLException {
    return db.transaction(sql -> {
      Sql.Row row = sql.need("refund stock snapshot", """
          SELECT r.status AS refund_status, s.status AS sub_status, h.quantity, h.released,
            t.valid, r.reason, (SELECT COUNT(*) FROM order_event WHERE sub_id=s.id) AS events
          FROM refund r JOIN shop_order s ON s.id=r.sub_id
          JOIN stock_hold h ON h.sub_id=s.id
          JOIN delivery_task t ON t.sub_id=s.id
          WHERE s.id=? AND r.id=? AND h.product_id='p1'
          """, scenario.sub(), scenario.refund());
      return new Snapshot(row.text("refund_status"), row.text("sub_status"), row.number("quantity"),
          row.number("released"), row.number("valid"), row.text("reason"), row.number("events"));
    });
  }

  private static Snapshot check(Database db, Scenario scenario, String refundStatus,
      String subStatus, long released, long taskValid) throws SQLException {
    Snapshot actual = snapshot(db, scenario);
    equal(refundStatus, actual.refundStatus(), "refund status");
    equal(subStatus, actual.subStatus(), "suborder status");
    equal(2L, actual.quantity(), "hold quantity");
    equal(released, actual.released(), "hold released flag");
    equal(taskValid, actual.taskValid(), "task validity flag");
    return actual;
  }

  private static void equal(Object expected, Object actual, String label) {
    if (!Objects.equals(expected, actual)) {
      throw new AssertionError(label + ": expected " + expected + ", found " + actual);
    }
  }
}