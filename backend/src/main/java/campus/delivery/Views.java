package campus.delivery;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Views {
  private Views() {}

  static List<Map<String, Object>> accounts(Sql sql) throws SQLException {
    return sql.rows(
        """
        SELECT id,name,role,shop_id AS shop,active FROM account ORDER BY
          CASE role WHEN 'customer' THEN 0 WHEN 'merchant' THEN 1 WHEN 'rider' THEN 2 ELSE 3 END,
          id
        """).stream().map(row -> row.output("active")).toList();
  }

  static Map<String, Object> state(Operation op, Actor actor) throws SQLException {
    List<Map<String, Object>> orders = visibleOrders(op, actor);
    List<Map<String, Object>> products = new ArrayList<>();
    for (Sql.Row product : op.sql().rows("SELECT * FROM product ORDER BY rowid")) {
      products.add(Catalog.viewProduct(op, product));
    }
    return Json.object("revision", op.sql().need("系统配置",
            "SELECT revision FROM settings WHERE id=1").number("revision"),
        "serverNow", op.now(), "userId", actor.id(), "users", accounts(op.sql()),
        "shops", shops(op), "products", products, "orders", orders,
        "addresses", addresses(op, actor), "carts", Shopping.cartView(op, actor),
        "refunds", refunds(op, actor, orders), "tasks", tasks(op, actor),
        "messages", op.sql().rows(
            """
            SELECT id,recipient,text,order_id AS "order",at,is_read AS read
            FROM message WHERE recipient=? ORDER BY id DESC
            """, actor.id()).stream().map(row -> row.output("read")).toList(),
        "logs", logs(op, actor), "favorites", favorites(op, actor),
        "statistics", Reporting.statistics(op, actor));
  }

  private static List<Map<String, Object>> shops(Operation op) throws SQLException {
    return op.sql().rows(
        """
        SELECT id,name,rating,sales,distance,fee,minimum AS min,open,reserve,hours,discount,
          threshold,category,image,address,description AS desc
        FROM shop ORDER BY rowid
        """).stream().map(row -> row.output("open", "reserve")).toList();
  }

  private static List<Map<String, Object>> addresses(Operation op, Actor actor)
      throws SQLException {
    if (!actor.is(Actor.CUSTOMER)) {
      return List.of();
    }
    return op.sql().rows("SELECT * FROM address_book WHERE owner=? ORDER BY rowid", actor.id())
        .stream().map(Sql.Row::output).toList();
  }

  private static List<String> favorites(Operation op, Actor actor) throws SQLException {
    return op.sql().rows("SELECT shop_id FROM favorite WHERE owner=?", actor.id())
        .stream().map(row -> actor.id() + ":" + row.text("shop_id")).toList();
  }

  private static List<Map<String, Object>> visibleOrders(Operation op, Actor actor)
      throws SQLException {
    List<Sql.Row> candidates = switch (actor.role()) {
      case Actor.ADMIN -> op.sql().rows(
          "SELECT * FROM order_header ORDER BY created DESC,rowid DESC");
      case Actor.CUSTOMER -> op.sql().rows(
          "SELECT * FROM order_header WHERE owner=? ORDER BY created DESC,rowid DESC", actor.id());
      case Actor.MERCHANT -> op.sql().rows(
          """
          SELECT h.* FROM order_header h WHERE EXISTS (
            SELECT 1 FROM shop_order s WHERE s.order_id=h.id AND s.shop_id=?
          ) AND EXISTS (SELECT 1 FROM payment p WHERE p.order_id=h.id AND p.success=1)
          ORDER BY h.created DESC,h.rowid DESC
          """, actor.shop());
      case Actor.RIDER -> op.sql().rows(
          """
          SELECT h.* FROM order_header h WHERE EXISTS (
            SELECT 1 FROM delivery_task t JOIN shop_order s ON s.id=t.sub_id
            WHERE s.order_id=h.id AND t.valid=1 AND t.rider=?
          ) ORDER BY h.created DESC,h.rowid DESC
          """, actor.id());
      default -> throw Problem.forbidden();
    };
    List<Map<String, Object>> orders = new ArrayList<>();
    for (Sql.Row order : candidates) {
      orders.add(orderView(op, actor, order));
    }
    return orders;
  }

  static Map<String, Object> orderView(Operation op, Actor actor, Sql.Row order)
      throws SQLException {
    String orderId = order.text("id");
    Sql.Row payment = Orders.payment(op, orderId);
    List<Map<String, Object>> subs = new ArrayList<>();
    List<Stage> states = new ArrayList<>();
    long total = 0;
    for (Sql.Row sub : Orders.suborders(op, orderId)) {
      if (actor.is(Actor.MERCHANT) && !actor.shop().equals(sub.text("shop_id"))) {
        continue;
      }
      Sql.Row task = op.sql().first("SELECT * FROM delivery_task WHERE sub_id=? AND valid=1",
          sub.text("id"));
      if (actor.is(Actor.RIDER) && (task == null || !actor.id().equals(task.text("rider")))) {
        continue;
      }
      subs.add(subView(op, sub, payment, order, task));
      states.add(Stage.of(sub));
      total += sub.number("total");
    }
    String owner = actor.is(Actor.CUSTOMER) || actor.is(Actor.ADMIN) ? order.text("owner") : null;
    return Json.object("id", orderId, "owner", owner, "created", order.number("created"),
        "scheduled", order.get("scheduled"), "mode", order.text("mode"),
        "note", actor.is(Actor.CUSTOMER) || actor.is(Actor.RIDER) ? order.text("note") : "",
        "address", orderAddress(op, actor, orderId), "subs", subs, "status", Stage.summary(states),
        "total", total, "payment", payment == null ? null : Json.object("id", payment.text("id"),
            "amount", total, "at", payment.number("created"), "method", payment.text("method")));
  }

  private static Map<String, Object> orderAddress(Operation op, Actor actor, String orderId)
      throws SQLException {
    if (!actor.is(Actor.CUSTOMER) && !actor.is(Actor.RIDER)) {
      return null;
    }
    Sql.Row address = op.sql().first(
        "SELECT name,phone,detail,note FROM order_address WHERE order_id=?",
        orderId);
    if (address == null) {
      return null;
    }
    if (actor.is(Actor.RIDER)) {
      String name = address.text("name");
      String phone = address.text("phone");
      return Json.object("name", name.substring(0, name.offsetByCodePoints(0, 1)),
          "phone", phone.substring(phone.length() - 4), "detail", address.text("detail"));
    }
    return address.output();
  }

  private static Map<String, Object> subView(Operation op, Sql.Row sub, Sql.Row payment,
      Sql.Row order, Sql.Row task) throws SQLException {
    String id = sub.text("id");
    List<Map<String, Object>> items = op.sql().rows(
        """
        SELECT product_id AS id,name,price,quantity AS qty,image,description AS desc
        FROM order_line WHERE sub_id=? ORDER BY rowid
        """, id).stream().map(Sql.Row::output).toList();
    List<Map<String, Object>> history = new ArrayList<>();
    for (Sql.Row event : op.sql().rows(
        """
        SELECT e.status, e.at, COALESCE(a.name,'系统') AS actor, e.reason
        FROM order_event e LEFT JOIN account a ON a.id=e.actor WHERE e.sub_id=? ORDER BY e.id
        """, id)) {
      Map<String, Object> publicEvent = event.output();
      publicEvent.put("status", Stage.of(event).label());
      history.add(publicEvent);
    }
    Stage stage = Stage.of(sub);
    boolean escalated = stage == Stage.AWAITING && payment != null
        && order.get("scheduled") == null
        && op.now() - payment.number("created") >= Housekeeping.MERCHANT_ESCALATION_DELAY;
    String prior = sub.text("prior_status");
    return Json.object("id", id, "shop", sub.text("shop_id"), "shopName", sub.text("shop_name"),
        "items", items, "goods", sub.number("goods"), "pack", 0, "fee", sub.number("fee"),
        "discount", sub.number("discount"), "total", sub.number("total"), "status", stage.label(),
        "history", history, "task", task == null ? null : task.text("id"),
        "reason", sub.text("reason"),
        "completedAt", sub.get("completed_at"), "escalated", escalated,
        "beforeException", prior == null ? null : Stage.valueOf(prior).label(),
        "dispute", Fulfillment.openDispute(op, id) != null);
  }

  private static List<Map<String, Object>> refunds(Operation op, Actor actor,
      List<Map<String, Object>> orders) throws SQLException {
    if (actor.is(Actor.RIDER)) {
      return List.of();
    }
    Set<String> visible = new HashSet<>();
    for (var order : orders) {
      for (Object sub : (List<?>) order.get("subs")) {
        visible.add((String) Json.asObject(sub).get("id"));
      }
    }
    List<Map<String, Object>> result = new ArrayList<>();
    for (Sql.Row refund : op.sql().rows(
        """
        SELECT r.id,r.sub_id AS sub,s.order_id AS "order",r.amount,r.status,
          r.reason,r.created,r.processed
        FROM refund r JOIN shop_order s ON s.id=r.sub_id ORDER BY r.created DESC,r.rowid DESC
        """)) {
      if (!visible.contains(refund.text("sub"))) {
        continue;
      }
      Map<String, Object> view = refund.output();
      view.put("status", switch (refund.text("status")) {
        case "PENDING" -> "待处理";
        case "SUCCESS" -> "已退款";
        case "FAILED" -> "退款失败";
        default -> throw new IllegalStateException("Unknown refund state");
      });
      result.add(view);
    }
    return result;
  }

  private static List<Map<String, Object>> tasks(Operation op, Actor actor) throws SQLException {
    if (!actor.is(Actor.RIDER) && !actor.is(Actor.ADMIN)) {
      return List.of();
    }
    String rider = actor.is(Actor.RIDER) ? actor.id() : null;
    List<Map<String, Object>> tasks = new ArrayList<>();
    for (Sql.Row task : op.sql().rows(
        """
        SELECT t.id,s.order_id AS "order",t.sub_id AS sub,t.rider,s.status,t.created,
          t.valid,t.previous FROM delivery_task t JOIN shop_order s ON s.id=t.sub_id
        WHERE (? IS NULL OR (t.rider=? AND t.valid=1)) ORDER BY t.created DESC,t.rowid DESC
        """, rider, rider)) {
      Map<String, Object> view = task.output("valid");
      view.put("status", task.flag("valid") ? Stage.of(task).label() : "已失效");
      tasks.add(view);
    }
    return tasks;
  }

  private static List<Map<String, Object>> logs(Operation op, Actor actor) throws SQLException {
    if (!actor.is(Actor.ADMIN)) {
      return List.of();
    }
    return op.sql().rows(
        """
        SELECT l.id,l.at,COALESCE(a.name,'系统') AS actor,l.actor AS actorId,
          l.action,l.target,l.reason,l.result FROM audit l LEFT JOIN account a ON a.id=l.actor
        ORDER BY l.id DESC
        """).stream().map(Sql.Row::output).toList();
  }
}
