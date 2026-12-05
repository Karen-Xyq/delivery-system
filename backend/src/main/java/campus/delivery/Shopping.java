package campus.delivery;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.math.BigDecimal;

final class Shopping {
  private Shopping() {}

  static Object updateCart(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    Sql.Row product = Catalog.product(op, params.id());
    Sql.Row old = op.sql().first("SELECT * FROM cart WHERE owner = ? AND product_id = ?",
        actor.id(), product.text("id"));
    int quantity = params.has("qty") ? params.integer("qty", 0, 99)
        : (old == null ? 0 : (int) old.number("quantity")) + params.integer("delta", -99, 99);
    Problem.require(quantity >= 0 && quantity <= 99, "数量必须为 0–99 的整数");
    if (quantity == 0) {
      op.sql().exec("DELETE FROM cart WHERE owner = ? AND product_id = ?", actor.id(), params.id());
    } else {
      if (!product.flag("listed") && (old == null || quantity > old.number("quantity"))) {
        throw Problem.conflict("该菜品已下架");
      }
      op.sql().exec(
          """
          INSERT INTO cart(owner,product_id,quantity,quoted_price,selected) VALUES (?,?,?,?,1)
          ON CONFLICT(owner,product_id) DO UPDATE SET quantity = excluded.quantity
          """, actor.id(), params.id(), quantity, product.number("price"));
    }
    return quantity;
  }

  static Object selectCart(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    int selected = params.flag("selected", true) ? 1 : 0;
    if (params.has("id")) {
      op.sql().exec("UPDATE cart SET selected=? WHERE owner=? AND product_id=?",
          selected, actor.id(), params.id());
    } else {
      op.sql().exec("UPDATE cart SET selected=? WHERE owner=?", selected, actor.id());
    }
    return null;
  }

  static Object clearCart(Operation op, Actor actor) throws SQLException {
    actor.require(Actor.CUSTOMER);
    op.sql().exec("DELETE FROM cart WHERE owner=?", actor.id());
    return null;
  }

  static Object confirmPrices(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    Map<String, Object> expected = Json.asObject(params.values().get("prices"));
    Problem.require(!expected.isEmpty() && expected.size() <= 150, "没有需要确认的菜品");
    for (var entry : expected.entrySet()) {
      String id = entry.getKey();
      long price = Catalog.product(op, id).number("price");
      Object selected = entry.getValue();
      if (!priceMatches(selected, price)) {
        throw Problem.conflict("价格再次变化，请核对后确认");
      }
      op.sql().exec("UPDATE cart SET quoted_price = ? WHERE owner = ? AND product_id = ?",
          price, actor.id(), id);
    }
    return null;
  }

  private static boolean priceMatches(Object selected, long price) {
    if (!(selected instanceof Number number)) {
      return false;
    }
    try {
      BigDecimal selectedPrice = number instanceof BigDecimal decimal
        ? decimal
        : new BigDecimal(number.toString());
      return selectedPrice.compareTo(BigDecimal.valueOf(price)) == 0;
    } catch (NumberFormatException exception) {
      return false;
    }
  }

  static Object favorite(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    String id = Catalog.shop(op, params.id()).text("id");
    int removed = op.sql().exec("DELETE FROM favorite WHERE owner=? AND shop_id=?", actor.id(), id);
    if (removed == 0) {
      op.sql().exec("INSERT INTO favorite(owner,shop_id) VALUES (?,?)", actor.id(), id);
    }
    return removed == 0;
  }

  static Object address(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    String id = params.text("id", 80);
    String name = params.required("name", 30, "联系人");
    String phone = params.required("phone", 11, "手机号");
    Problem.require(phone.matches("1[0-9]{10}"), "请填写 11 位手机号");
    String detail = params.required("detail", 200, "详细地址");
    String note = params.text("note", 200);
    if (id.isEmpty()) {
      id = Operation.id("AD");
      op.sql().exec("INSERT INTO address_book VALUES (?,?,?,?,?,?)",
          id, actor.id(), name, phone, detail, note);
    } else {
      ownedAddress(op, actor, id);
      op.sql().exec("UPDATE address_book SET name=?,phone=?,detail=?,note=? WHERE id=?",
          name, phone, detail, note, id);
    }
    op.audit(actor, "保存常用地址", id, "", "成功");
    return id;
  }

  static Sql.Row ownedAddress(Operation op, Actor actor, String id) throws SQLException {
    return op.sql().need("本人收货地址", "SELECT * FROM address_book WHERE id=? AND owner=?",
        id, actor.id());
  }

  static Object deleteAddress(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.CUSTOMER);
    String id = ownedAddress(op, actor, params.id()).text("id");
    op.sql().exec("DELETE FROM address_book WHERE id=?", id);
    op.audit(actor, "删除常用地址", id, "", "成功");
    return null;
  }

  static Map<String, Object> cartView(Operation op, Actor actor) throws SQLException {
    Map<String, Object> result = new LinkedHashMap<>();
    if (actor.is(Actor.CUSTOMER)) {
      result.put(actor.id(), op.sql().rows(
          """
          SELECT product_id AS id, quantity AS qty, quoted_price AS price, selected
          FROM cart WHERE owner = ? ORDER BY rowid
          """, actor.id()).stream().map(row -> row.output("selected")).toList());
    }
    return result;
  }
}
