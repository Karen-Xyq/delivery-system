package campus.delivery;

import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Map;

final class DeliveryApplication {
  private final Database database;
  private final Clock clock;

  DeliveryApplication(Database database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  List<Map<String, Object>> accounts() throws SQLException {
    return database.transaction(Views::accounts);
  }

  Map<String, Object> state(String user) throws SQLException {
    return database.transaction(sql -> {
      Actor actor = Actor.authenticate(sql, user);
      Operation op = Operation.open(sql, clock);
      Housekeeping.tick(op);
      return Views.state(op, actor);
    });
  }

  Map<String, Object> action(String user, String action, Params params) throws SQLException {
    try {
      return database.transaction(sql -> {
        Actor actor = Actor.authenticate(sql, user);
        Operation op = Operation.open(sql, clock);
        Housekeeping.tick(op);
        Object result = apply(op, actor, action, params);
        revise(sql);
        return Json.object("result", result, "state", Views.state(Operation.open(sql, clock), actor));
      });
    } catch (Problem problem) {
      if (problem.status() == 401) {
        throw problem;
      }
      // The business transaction has rolled back. Keep its rejection separate from business data.
      database.transaction(sql -> {
        Actor actor = Actor.authenticate(sql, user);
        Operation op = Operation.open(sql, clock);
        op.audit(actor, action, auditTarget(params), problem.getMessage(), "拒绝");
        revise(sql);
        return null;
      });
      throw problem;
    }
  }

  List<Map<String, Object>> search(String user, Params params) throws SQLException {
    return database.transaction(sql -> {
      Actor actor = Actor.authenticate(sql, user);
      Operation op = Operation.open(sql, clock);
      Housekeeping.tick(op);
      return OrderSearch.find(op, actor, params);
    });
  }

  private static String auditTarget(Params params) {
    for (String key : List.of("sub", "id", "task", "refund")) {
      Object value = params.values().get(key);
      if (value instanceof String id && id.length() <= 80) {
        return id;
      }
    }
    return "system";
  }

  static void revise(Sql sql) throws SQLException {
    sql.exec("UPDATE settings SET revision=revision+1 WHERE id=1");
  }

  private static Object apply(Operation op, Actor actor, String action, Params p)
      throws SQLException {
    return switch (action) {
      case "cart" -> Shopping.updateCart(op, actor, p);
      case "selectCart" -> Shopping.selectCart(op, actor, p);
      case "clearCart" -> Shopping.clearCart(op, actor);
      case "confirmPrices" -> Shopping.confirmPrices(op, actor, p);
      case "favorite" -> Shopping.favorite(op, actor, p);
      case "address" -> Shopping.address(op, actor, p);
      case "deleteAddress" -> Shopping.deleteAddress(op, actor, p);
      case "create" -> Orders.create(op, actor, p);
      case "pay" -> Orders.pay(op, actor, p);
      case "cancel" -> Orders.cancel(op, actor, p);
      case "accept", "reject", "ready", "pickupConfirm" -> Fulfillment.merchant(op, actor, action, p);
      case "take", "deliver", "exception" -> Fulfillment.rider(op, actor, action, p);
      case "dispute" -> Fulfillment.dispute(op, actor, p);
      case "resolve" -> Fulfillment.resolve(op, actor, p);
      case "reassign" -> Fulfillment.reassign(op, actor, p);
      case "refund" -> Refunds.process(op, actor, p);
      case "product" -> Catalog.saveProduct(op, actor, p);
      case "shop" -> Catalog.saveShop(op, actor, p);
      case "readMessages" -> Administration.readMessages(op, actor);
      case "account" -> Administration.account(op, actor, p);
      case "advance" -> Housekeeping.advance(op, actor, p);
      default -> throw new Problem(400, "UNKNOWN_ACTION", "未知操作");
    };
  }
}
