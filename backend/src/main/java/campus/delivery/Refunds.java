package campus.delivery;

import java.sql.SQLException;

final class Refunds {
  private Refunds() {}

  static String request(Operation op, Operation.RowPair pair, String reason) throws SQLException {
    String subId = pair.sub().text("id");
    String orderId = pair.header().text("id");
    Sql.Row existing = op.sql().first("SELECT id FROM refund WHERE sub_id=?", subId);
    if (existing != null) {
      return existing.text("id");
    }
    Sql.Row payment = Orders.payment(op, orderId);
    if (payment == null) {
      throw Problem.conflict("未支付订单无需退款");
    }
    String id = Operation.id("F");
    op.sql().exec(
        """
        INSERT INTO refund(id,sub_id,payment_id,amount,status,reason,created)
        VALUES (?,?,?,?,'PENDING',?,?)
        """, id, subId, payment.text("id"), pair.sub().number("total"), reason, op.now());
    op.audit(null, "创建退款", id, reason, "成功");
    notifyAdmins(op, orderId, "待处理退款：" + subId);
    return id;
  }

  static Object process(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.ADMIN);
    String id = params.required("refund", 80, "退款单编号");
    Sql.Row refund = op.sql().need("退款单",
        """
        SELECT r.*, s.order_id, p.amount AS paid_amount FROM refund r
        JOIN shop_order s ON s.id=r.sub_id JOIN payment p ON p.id=r.payment_id
        WHERE r.id=?
        """, id);
    if ("SUCCESS".equals(refund.text("status"))) {
      return id;
    }
    String reason = params.reason();
    boolean success = !params.flag("failure", false);
    if (success) {
      long refunded = op.sql().need("账款",
          """
          SELECT COALESCE(SUM(amount),0) AS amount FROM refund
          WHERE payment_id=? AND status='SUCCESS'
          """, refund.text("payment_id")).number("amount");
      if (refunded + refund.number("amount") > refund.number("paid_amount")) {
        throw Problem.conflict("累计退款不能超过实付金额");
      }
    }
    op.sql().exec("UPDATE refund SET status=?,reason=?,processed=? WHERE id=?",
        success ? "SUCCESS" : "FAILED", reason, op.now(), id);
    String orderId = refund.text("order_id");
    var pair = op.suborder(orderId, refund.text("sub_id"));
    op.audit(actor, "模拟退款", id, reason, success ? "成功" : "失败");
    op.message(pair.header().text("owner"), success ? "退款已处理：" + pair.sub().text("shop_name")
        : "退款处理失败，平台可重试", orderId, null);
    if (success && Stage.of(pair.sub()) == Stage.EXCEPTION) {
      op.sql().exec("UPDATE delivery_task SET valid=0 WHERE sub_id=?", refund.text("sub_id"));
      Inventory.release(op, pair.sub().text("id"));
      op.move(actor, pair, Stage.CANCELLED, reason);
    }
    return id;
  }

  static void notifyAdmins(Operation op, String orderId, String content) throws SQLException {
    for (Sql.Row admin : op.sql().rows("SELECT id FROM account WHERE role='admin' AND active=1")) {
      op.message(admin.text("id"), content, orderId, null);
    }
  }
}
