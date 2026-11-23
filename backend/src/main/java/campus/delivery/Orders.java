package campus.delivery;

import static campus.delivery.Operation.MINUTE;

import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Orders {
  static final long PAYMENT_WINDOW = 15 * MINUTE;

  private Orders() {}

  static String create(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    String request = params.required("request", 80, "提交编号");
    Sql.Row existing = op.sql().first("SELECT id FROM order_header WHERE owner=? AND request_key=?",
        actor.id(), request);
    if (existing != null) {
      return existing.text("id");
    }
    String mode = params.text("mode", 10);
    Problem.require(Set.of("delivery", "pickup").contains(mode), "请选择配送或自取");
    Long scheduled = reservation(op, params);
    final Sql.Row address = "delivery".equals(mode)
        ? Shopping.ownedAddress(op, actor, params.required("address", 80, "配送地址")) : null;
    List<CartLine> cart = selectedLines(op, actor);
    Problem.require(!cart.isEmpty(), "请选择要下单的菜品");
    Map<String, List<CartLine>> byShop = groupByShop(op, cart, scheduled);
    List<Quote> quotes = new ArrayList<>();
    for (var group : byShop.entrySet()) {
      quotes.add(quote(op, mode, scheduled, group.getKey(), group.getValue()));
    }
    String orderId = Operation.id("O");
    long total = quotes.stream().mapToLong(Quote::total).sum();
    op.sql().exec(
        """
        INSERT INTO order_header(id,owner,request_key,created,scheduled,mode,note,total)
        VALUES (?,?,?,?,?,?,?,?)
        """, orderId, actor.id(), request, op.now(), scheduled, mode,
        params.text("note", 200), total);
    if (address != null) {
      op.sql().exec("INSERT INTO order_address VALUES (?,?,?,?,?)", orderId, address.text("name"),
          address.text("phone"), address.text("detail"), address.text("note"));
    }
    for (Quote quote : quotes) {
      saveQuote(op, actor, orderId, quote);
    }
    op.sql().exec("DELETE FROM cart WHERE owner=? AND selected=1", actor.id());
    op.audit(actor, "创建订单", orderId, quotes.size() + " 家店铺", "成功");
    return orderId;
  }

  private static Long reservation(Operation op, Params params) {
    String value = params.text("scheduled", 30);
    if (value.isBlank()) {
      return null;
    }
    try {
      long time = LocalDateTime.parse(value)
          .atZone(Operation.CAMPUS_ZONE).toInstant().toEpochMilli();
      Problem.require(time > op.now() && time <= op.now() + 7 * 24 * 60 * MINUTE,
          "预约时间须在未来 7 天内");
      return time;
    } catch (DateTimeException | ArithmeticException exception) {
      throw new Problem(400, "VALIDATION", "预约时间格式不正确");
    }
  }

  private static List<CartLine> selectedLines(Operation op, Actor actor) throws SQLException {
    List<CartLine> selected = new ArrayList<>();
    for (Sql.Row row : op.sql().rows(
        "SELECT * FROM cart WHERE owner=? AND selected=1 ORDER BY rowid", actor.id())) {
      selected.add(new CartLine(Catalog.product(op, row.text("product_id")),
          (int) row.number("quantity"), row.number("quoted_price")));
    }
    return selected;
  }

  private static Map<String, List<CartLine>> groupByShop(Operation op, List<CartLine> cart,
      Long scheduled) throws SQLException {
    String serviceDay = scheduled == null ? op.today() : Operation.date(scheduled).toString();
    Map<String, List<CartLine>> groups = new LinkedHashMap<>();
    for (CartLine line : cart) {
      Sql.Row product = line.product();
      Inventory.check(op, product, line.quantity(), serviceDay);
      if (line.quotedPrice() != product.number("price")) {
        throw Problem.conflict(product.text("name") + "价格已变化，请重新确认");
      }
      groups.computeIfAbsent(product.text("shop_id"), ignored -> new ArrayList<>()).add(line);
    }
    return groups;
  }

  private static Quote quote(Operation op, String mode, Long scheduled, String shopId,
      List<CartLine> lines) throws SQLException {
    Sql.Row shop = Catalog.shop(op, shopId);
    if (!(scheduled == null ? shop.flag("open") : shop.flag("reserve"))) {
      throw Problem.conflict(shop.text("name") + (scheduled == null ? "休息中" : "未开放预约"));
    }
    long goods = lines.stream().mapToLong(CartLine::subtotal).sum();
    boolean delivery = "delivery".equals(mode);
    Problem.require(!delivery || goods >= shop.number("minimum"), shop.text("name") + "未达到起送金额");
    long fee = delivery ? shop.number("fee") : 0;
    long threshold = shop.number("threshold");
    long discount = threshold > 0 && goods >= threshold ? shop.number("discount") : 0;
    return new Quote(shopId, shop.text("name"), lines, goods, fee, discount);
  }

  private static void saveQuote(Operation op, Actor actor, String orderId, Quote quote)
      throws SQLException {
    String subId = Operation.id("S");
    op.sql().exec(
        """
        INSERT INTO shop_order(id,order_id,shop_id,shop_name,goods,fee,discount,total,status)
        VALUES (?,?,?,?,?,?,?,?,'UNPAID')
        """, subId, orderId, quote.shop(), quote.name(), quote.goods(), quote.fee(),
        quote.discount(), quote.total());
    for (CartLine line : quote.lines()) {
      Sql.Row product = line.product();
      op.sql().exec("INSERT INTO order_line VALUES (?,?,?,?,?,?,?)", subId, product.text("id"),
          product.text("name"), product.number("price"), line.quantity(), product.text("image"),
          product.text("description"));
    }
    op.event(actor, subId, Stage.UNPAID, "");
  }

  static String pay(Operation op, Actor actor, Params params) throws SQLException {
    Sql.Row order = ownedOrder(op, actor, params.id());
    String orderId = order.text("id");
    if (payment(op, orderId) != null) {
      return orderId;
    }
    List<Sql.Row> subs = suborders(op, orderId);
    for (Sql.Row sub : subs) {
      Stage.of(sub).require(Stage.UNPAID);
    }
    if (op.now() >= order.number("created") + PAYMENT_WINDOW) {
      throw Problem.conflict("订单已超过支付有效期");
    }
    Long scheduled = order.get("scheduled") == null ? null : order.number("scheduled");
    if (scheduled != null && scheduled <= op.now()) {
      throw Problem.conflict("预约时间已过，请重新下单");
    }
    String method = params.text("method", 40);
    if (method.isBlank()) {
      method = "微信（模拟）";
    }
    Problem.require(Set.of("微信（模拟）", "支付宝（模拟）").contains(method), "支付方式无效");
    boolean success = !params.flag("failure", false);
    String serviceDay = scheduled == null ? op.today() : Operation.date(scheduled).toString();
    for (Sql.Row sub : subs) {
      Sql.Row shop = Catalog.shop(op, sub.text("shop_id"));
      if (!(scheduled == null ? shop.flag("open") : shop.flag("reserve"))) {
        throw Problem.conflict(shop.text("name") + "当前无法受理");
      }
      List<Sql.Row> lines = op.sql().rows(
          "SELECT * FROM order_line WHERE sub_id=?", sub.text("id"));
      if (success) {
        Inventory.commit(op, sub.text("id"), lines, serviceDay);
      } else {
        for (Sql.Row line : lines) {
          Inventory.check(op, Catalog.product(op, line.text("product_id")),
              (int) line.number("quantity"), serviceDay);
        }
      }
    }
    op.sql().exec("INSERT INTO payment VALUES (?,?,?,?,?,?)",
        Operation.id("PAY"), orderId, order.number("total"), success ? 1 : 0, method, op.now());
    op.audit(actor, "模拟支付", orderId, success ? "" : "主动模拟失败", success ? "成功" : "失败");
    if (success) {
      for (Sql.Row sub : subs) {
        op.move(actor, new Operation.RowPair(order, sub), Stage.AWAITING, "");
        String message = scheduled == null
            ? "收到已支付订单：" + sub.text("id") : "收到预约订单：" + sub.text("id");
        notifyMerchant(op, sub.text("shop_id"), orderId, message, null);
      }
    }
    return orderId;
  }

  static Object cancel(Operation op, Actor actor, Params params) throws SQLException {
    Sql.Row order = ownedOrder(op, actor, params.id());
    String id = order.text("id");
    List<Sql.Row> subs = params.has("sub")
        ? List.of(op.suborder(id, params.subId()).sub()) : suborders(op, id);
    if (params.has("sub") && payment(op, id) == null) {
      throw Problem.conflict("未支付订单请整单取消");
    }
    for (Sql.Row sub : subs) {
      Stage status = Stage.of(sub);
      if (status == Stage.CANCELLED || status == Stage.REJECTED) {
        continue;
      }
      if (status != Stage.UNPAID && status != Stage.AWAITING) {
        throw Problem.conflict("已有店铺接单，请联系平台处理");
      }
      Inventory.release(op, sub.text("id"));
      Operation.RowPair pair = new Operation.RowPair(order, sub);
      op.move(actor, pair, Stage.CANCELLED, "顾客取消");
      if (status == Stage.AWAITING) {
        Refunds.request(op, pair, "顾客取消");
        notifyMerchant(op, sub.text("shop_id"), id, "顾客已取消：" + sub.text("id"), null);
      }
    }
    return null;
  }

  static Sql.Row ownedOrder(Operation op, Actor actor, String id) throws SQLException {
    actor.require(Actor.CUSTOMER);
    return op.sql().need("本人订单", "SELECT * FROM order_header WHERE id=? AND owner=?",
        id, actor.id());
  }

  static List<Sql.Row> suborders(Operation op, String orderId) throws SQLException {
    return op.sql().rows("SELECT * FROM shop_order WHERE order_id=? ORDER BY rowid", orderId);
  }

  static Sql.Row payment(Operation op, String orderId) throws SQLException {
    return op.sql().first("SELECT * FROM payment WHERE order_id=? AND success=1", orderId);
  }

  static void notifyMerchant(Operation op, String shopId, String orderId, String text, String key)
      throws SQLException {
    for (Sql.Row merchant : op.sql().rows(
        "SELECT id FROM account WHERE shop_id=? AND role='merchant' AND active=1", shopId)) {
      op.message(merchant.text("id"), text, orderId, key);
    }
  }

  private record CartLine(Sql.Row product, int quantity, long quotedPrice) {
    long subtotal() {
      return product.number("price") * quantity;
    }
  }

  private record Quote(String shop, String name, List<CartLine> lines, long goods,
      long fee, long discount) {
    long total() {
      return goods + fee - discount;
    }
  }
}
