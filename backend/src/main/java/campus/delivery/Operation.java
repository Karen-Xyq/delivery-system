package campus.delivery;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

record Operation(Sql sql, long now) {
  static final ZoneId CAMPUS_ZONE = ZoneId.of("Asia/Shanghai");
  static final long MINUTE = 60_000L;

  static Operation open(Sql sql, Clock clock) throws SQLException {
    long offset = sql.need("系统配置", "SELECT clock_offset FROM settings WHERE id = 1")
        .number("clock_offset");
    return new Operation(sql, clock.millis() + offset);
  }

  static String id(String prefix) {
    return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
  }

  static LocalDate date(long instant) {
    return Instant.ofEpochMilli(instant).atZone(CAMPUS_ZONE).toLocalDate();
  }

  String today() {
    return date(now).toString();
  }

  void audit(Actor actor, String action, String target, String reason, String result)
      throws SQLException {
    sql.exec("INSERT INTO audit(actor,action,target,reason,result,at) VALUES (?,?,?,?,?,?)",
        actor == null ? null : actor.id(), action, target, reason, result, now);
  }

  RowPair suborder(String orderId, String subId) throws SQLException {
    Sql.Row header = sql.need("订单", "SELECT * FROM order_header WHERE id = ?", orderId);
    Sql.Row sub = sql.need("子订单", "SELECT * FROM shop_order WHERE id = ? AND order_id = ?",
        subId, orderId);
    return new RowPair(header, sub);
  }

  void move(Actor actor, RowPair pair, Stage next, String reason) throws SQLException {
    String subId = pair.sub().text("id");
    int updated = sql.exec(
        """
        UPDATE shop_order SET status = ?, reason = ?,
          picked_at = CASE WHEN ? = 'PICKED_UP' THEN ? ELSE picked_at END,
          completed_at = CASE WHEN ? = 'COMPLETE' THEN ? ELSE completed_at END
        WHERE id = ? AND status = ?
        """, next.name(), reason, next.name(), now, next.name(), now, subId,
        pair.sub().text("status"));
    if (updated != 1) {
      throw Problem.conflict("订单状态已变化，请重试");
    }
    event(actor, subId, next, reason);
    DeliveryApplication.revise(sql);
    audit(actor, Stage.of(pair.sub()).label() + " → " + next.label(), subId, reason, "成功");
    message(pair.header().text("owner"), pair.sub().text("shop_name") + "：" + next.label(),
        pair.header().text("id"), null);
  }

  void event(Actor actor, String subId, Stage status, String reason) throws SQLException {
    sql.exec("INSERT INTO order_event(sub_id,actor,status,reason,at) VALUES (?,?,?,?,?)",
        subId, actor == null ? null : actor.id(), status.name(), reason, now);
  }

  void message(String recipient, String content, String orderId, String uniqueKey)
      throws SQLException {
    int inserted = sql.exec(
        """
        INSERT INTO message(recipient,text,order_id,at,unique_key) VALUES (?,?,?,?,?)
        ON CONFLICT(recipient,unique_key) DO NOTHING
        """, recipient, content, orderId, now, uniqueKey);
    if (inserted > 0) {
      DeliveryApplication.revise(sql);
    }
  }

  record RowPair(Sql.Row header, Sql.Row sub) {}
}
