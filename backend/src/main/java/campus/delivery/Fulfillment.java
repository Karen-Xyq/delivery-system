package campus.delivery;

import java.sql.SQLException;
import java.util.Set;

final class Fulfillment {
  private Fulfillment() {}

  static Object merchant(Operation op, Actor actor, String action, Params params)
      throws SQLException {
    actor.require(Actor.MERCHANT);
    var pair = op.suborder(params.id(), params.subId());
    actor.checkShop(pair.sub().text("shop_id"));
    String orderId = pair.header().text("id");
    if (Orders.payment(op, orderId) == null) {
      throw Problem.forbidden();
    }
    Stage stage = Stage.of(pair.sub());
    switch (action) {
      case "accept" -> {
        stage.require(Stage.AWAITING);
        Object appointment = pair.header().get("scheduled");
        if (appointment != null && Operation.date(pair.header().number("scheduled"))
            .isAfter(Operation.date(op.now()))) {
          throw Problem.conflict("预约订单在预约当天受理");
        }
        op.move(actor, pair, Stage.PREPARING, "");
      }
      case "reject" -> {
        stage.require(Stage.AWAITING);
        String reason = params.reason();
        Inventory.release(op, pair.sub().text("id"));
        op.move(actor, pair, Stage.REJECTED, reason);
        Refunds.request(op, pair, reason);
      }
      case "ready" -> {
        stage.require(Stage.PREPARING);
        op.move(actor, pair, Stage.READY, "");
        if (isDelivery(pair)) {
          chooseDefaultRider(op, pair);
        }
      }
      case "pickupConfirm" -> {
        Problem.require(!isDelivery(pair), "只能确认到店自取订单");
        stage.require(Stage.READY);
        op.move(actor, pair, Stage.PICKED_UP, "");
      }
      default -> throw new IllegalStateException(action);
    }
    return null;
  }

  private static void chooseDefaultRider(Operation op, Operation.RowPair pair) throws SQLException {
    Sql.Row rider = op.sql().first(
        """
        SELECT a.id, COUNT(task.id) AS pending FROM account a
        LEFT JOIN (
          SELECT t.id, t.rider FROM delivery_task t JOIN shop_order s ON s.id = t.sub_id
          WHERE t.valid=1 AND s.status IN ('READY','ON_ROUTE','EXCEPTION')
        ) task ON task.rider=a.id
        WHERE a.role='rider' AND a.active=1 GROUP BY a.id ORDER BY pending, a.id LIMIT 1
        """);
    if (rider == null) {
      Refunds.notifyAdmins(op, pair.header().text("id"), "暂无可用配送员：" + pair.sub().text("id"));
    } else {
      assign(op, null, pair, rider.text("id"), "自动分配给当前活动任务数最少的配送员");
    }
  }

  static Object reassign(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.ADMIN);
    var pair = op.suborder(params.id(), params.subId());
    Stage stage = Stage.of(pair.sub());
    if (!isDelivery(pair)
        || !Set.of(Stage.READY, Stage.ON_ROUTE, Stage.EXCEPTION).contains(stage)) {
      throw Problem.conflict("当前状态不能分配配送员");
    }
    String riderId = params.required("rider", 80, "配送员");
    Actor rider = Actor.authenticate(op.sql(), riderId);
    rider.require(Actor.RIDER);
    String reason = params.reason();
    if (stage == Stage.EXCEPTION) {
      ensureNoRefund(op, pair);
      op.move(actor, pair, priorStage(pair), reason);
    }
    return assign(op, actor, pair, riderId, reason);
  }

  private static String assign(Operation op, Actor actor, Operation.RowPair pair, String rider,
      String reason) throws SQLException {
    String subId = pair.sub().text("id");
    Sql.Row task = op.sql().first("SELECT id,rider FROM delivery_task WHERE sub_id=? AND valid=1",
        subId);
    String previous = null;
    if (task != null) {
      if (task.text("rider").equals(rider)) {
        return task.text("id");
      }
      previous = task.text("id");
      op.sql().exec("UPDATE delivery_task SET valid=0 WHERE id=?", previous);
    }
    String id = Operation.id("D");
    op.sql().exec("INSERT INTO delivery_task VALUES (?,?,?,1,?,?)",
        id, subId, rider, op.now(), previous);
    op.audit(actor, previous == null ? "配送分配" : "改派配送", subId, reason, "成功");
    op.message(rider, "新增配送任务：" + pair.sub().text("shop_name"),
        pair.header().text("id"), null);
    return id;
  }

  static Object rider(Operation op, Actor actor, String action, Params params) throws SQLException {
    actor.require(Actor.RIDER);
    String taskId = params.required("task", 80, "配送任务编号");
    Sql.Row task = op.sql().need("配送任务",
        """
        SELECT t.*, s.order_id FROM delivery_task t JOIN shop_order s ON s.id=t.sub_id
        WHERE t.id=? AND t.valid=1 AND t.rider=?
        """, taskId, actor.id());
    var pair = op.suborder(task.text("order_id"), task.text("sub_id"));
    Stage stage = Stage.of(pair.sub());
    switch (action) {
      case "take" -> {
        stage.require(Stage.READY);
        op.move(actor, pair, Stage.ON_ROUTE, "");
      }
      case "deliver" -> {
        stage.require(Stage.ON_ROUTE);
        op.move(actor, pair, Stage.DELIVERED, "");
        op.move(null, op.suborder(task.text("order_id"), task.text("sub_id")), Stage.COMPLETE,
            "配送已确认送达");
      }
      case "exception" -> {
        if (stage != Stage.READY && stage != Stage.ON_ROUTE) {
          throw Problem.conflict("当前状态不能上报配送异常");
        }
        String reason = params.reason();
        op.sql().exec("UPDATE shop_order SET prior_status=? WHERE id=?",
            stage.name(), task.text("sub_id"));
        op.move(actor, pair, Stage.EXCEPTION, reason);
        Refunds.notifyAdmins(op, task.text("order_id"), "配送异常：" + task.text("sub_id"));
      }
      default -> throw new IllegalStateException(action);
    }
    return null;
  }

  static Object dispute(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    var pair = op.suborder(params.id(), params.subId());
    actor.checkOwner(pair.header().text("owner"));
    Stage.of(pair.sub()).require(Stage.PICKED_UP);
    if (openDispute(op, params.subId()) != null) {
      return null;
    }
    String id = Operation.id("I");
    op.sql().exec("INSERT INTO pickup_dispute VALUES (?,?,1,?,NULL)", id, params.subId(), op.now());
    op.audit(actor, "自取争议", params.subId(), "顾客反馈未成功取餐", "成功");
    Refunds.notifyAdmins(op, params.id(), "自取争议：" + params.subId());
    return id;
  }

  static Object resolve(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.ADMIN);
    var pair = op.suborder(params.id(), params.subId());
    String reason = params.reason();
    String next = params.required("next", 20, "处理结果");
    Sql.Row dispute = openDispute(op, params.subId());
    if (dispute != null) {
      Stage.of(pair.sub()).require(Stage.PICKED_UP);
      Stage result = switch (next) {
        case "待取餐" -> Stage.READY;
        case "已完成" -> Stage.COMPLETE;
        default -> throw Problem.conflict("请选择自取争议的处理结果");
      };
      op.sql().exec("UPDATE pickup_dispute SET open=0,resolution=? WHERE id=?",
          reason, dispute.text("id"));
      op.move(actor, pair, result, reason);
      return null;
    }
    Stage.of(pair.sub()).require(Stage.EXCEPTION);
    if ("refund".equals(next)) {
      return Refunds.request(op, pair, reason);
    }
    Stage prior = priorStage(pair);
    Problem.require(prior.label().equals(next), "只能恢复异常前的状态");
    ensureNoRefund(op, pair);
    op.move(actor, pair, prior, reason);
    return null;
  }

  static Sql.Row openDispute(Operation op, String subId) throws SQLException {
    return op.sql().first("SELECT id FROM pickup_dispute WHERE sub_id=? AND open=1", subId);
  }

  private static Stage priorStage(Operation.RowPair pair) {
    return Stage.valueOf(pair.sub().text("prior_status"));
  }

  private static boolean isDelivery(Operation.RowPair pair) {
    return "delivery".equals(pair.header().text("mode"));
  }

  private static void ensureNoRefund(Operation op, Operation.RowPair pair) throws SQLException {
    if (op.sql().first("SELECT id FROM refund WHERE sub_id=?", pair.sub().text("id")) != null) {
      throw Problem.conflict("已提交退款，请继续完成退款处理");
    }
  }
}
