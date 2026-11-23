package campus.delivery;

import static campus.delivery.Operation.MINUTE;

import java.sql.SQLException;
import java.util.Set;

final class Housekeeping {
  static final long MERCHANT_ESCALATION_DELAY = 15 * MINUTE;

  private static final long MERCHANT_REMINDER_DELAY = 3 * MINUTE;
  private static final long PICKUP_COMPLETION_DELAY = 30 * MINUTE;
  private static final Set<Integer> DEMO_STEPS = Set.of(1, 3, 5, 15, 30, 1440);

  private Housekeeping() {}

  static void tick(Operation op) throws SQLException {
    expireUnpaid(op);
    completePickups(op);
    remindMerchants(op);
  }

  private static void expireUnpaid(Operation op) throws SQLException {
    for (Sql.Row row : op.sql().rows(
        """
        SELECT s.order_id, s.id FROM shop_order s JOIN order_header h ON h.id=s.order_id
        WHERE s.status='UNPAID' AND h.created <= ?
        """, op.now() - Orders.PAYMENT_WINDOW)) {
      var pair = op.suborder(row.text("order_id"), row.text("id"));
      op.move(null, pair, Stage.CANCELLED, "15 分钟未支付");
    }
  }

  private static void completePickups(Operation op) throws SQLException {
    for (Sql.Row row : op.sql().rows(
        """
        SELECT s.order_id, s.id FROM shop_order s WHERE s.status='PICKED_UP'
          AND s.picked_at <= ?
          AND NOT EXISTS (SELECT 1 FROM pickup_dispute d WHERE d.sub_id=s.id AND d.open=1)
        """, op.now() - PICKUP_COMPLETION_DELAY)) {
      var pair = op.suborder(row.text("order_id"), row.text("id"));
      op.move(null, pair, Stage.COMPLETE, "取餐满 30 分钟且没有未处理争议");
    }
  }

  private static void remindMerchants(Operation op) throws SQLException {
    for (Sql.Row row : op.sql().rows(
        """
        SELECT s.order_id, s.id, s.shop_id, h.scheduled, p.created AS paid_at
        FROM shop_order s JOIN order_header h ON h.id=s.order_id
        JOIN payment p ON p.order_id=h.id AND p.success=1
        WHERE s.status='AWAITING'
        """)) {
      String orderId = row.text("order_id");
      String subId = row.text("id");
      if (row.get("scheduled") != null) {
        long scheduled = row.number("scheduled");
        if (!Operation.date(scheduled).isAfter(Operation.date(op.now()))) {
          Orders.notifyMerchant(op, row.text("shop_id"), orderId, "预约订单今天可接单：" + subId,
              "reservation:" + subId);
        }
        continue;
      }
      long elapsed = op.now() - row.number("paid_at");
      if (elapsed >= MERCHANT_REMINDER_DELAY) {
        Orders.notifyMerchant(op, row.text("shop_id"), orderId, "待接单超过 3 分钟：" + subId,
            "wait:" + subId);
      }
      if (elapsed >= MERCHANT_ESCALATION_DELAY) {
        for (Sql.Row admin : op.sql().rows(
            "SELECT id FROM account WHERE role='admin' AND active=1")) {
          op.message(admin.text("id"), "需要协调待接单订单：" + subId, orderId, "escalate:" + subId);
        }
      }
    }
  }

  static Object advance(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.ADMIN);
    int minutes = params.integer("minutes", 1, 1440);
    Problem.require(DEMO_STEPS.contains(minutes), "无效的演示时长");
    op.sql().exec("UPDATE settings SET clock_offset=clock_offset+? WHERE id=1", minutes * MINUTE);
    Operation later = new Operation(op.sql(), op.now() + minutes * MINUTE);
    later.audit(actor, "推进演示时钟", "system", minutes + " 分钟", "成功");
    tick(later);
    return null;
  }
}
