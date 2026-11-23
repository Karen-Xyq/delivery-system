package campus.delivery;

import java.sql.SQLException;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Map;

final class Catalog {
  private static final String DEFAULT_IMAGE = "b7cf1424e354b64b37c9c9c00287df0fc4752982.png";

  private Catalog() {}

  static Sql.Row product(Operation op, String id) throws SQLException {
    return op.sql().need("菜品", "SELECT * FROM product WHERE id = ?", id);
  }

  static Sql.Row shop(Operation op, String id) throws SQLException {
    return op.sql().need("店铺", "SELECT * FROM shop WHERE id = ?", id);
  }

  static String saveProduct(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.MERCHANT);
    String id = params.text("id", 80);
    String name = params.required("name", 60, "菜品名称");
    int price = params.integer("price", 0, 10_000_000);
    int stock = params.integer("stock", 0, 100_000);
    int futureStock = params.integer("futureStock", 0, 100_000);
    String category = params.required("category", 50, "分类");
    String description = params.text("desc", 200);
    boolean listed = params.flag("listed", true);
    if (id.isEmpty()) {
      id = Operation.id("P");
      op.sql().exec(
          """
          INSERT INTO product (id,shop_id,name,price,daily_capacity,
            future_capacity,category,description,image,listed)
          VALUES (?,?,?,?,?,?,?,?,?,?)
          """, id, actor.shop(), name, price, stock, futureStock, category, description,
          DEFAULT_IMAGE, listed ? 1 : 0);
    } else {
      Sql.Row previous = product(op, id);
      actor.checkShop(previous.text("shop_id"));
      int existingStock = Inventory.remaining(op, previous, op.today());
      if (params.integer("expectedStock", 0, 100_000, existingStock) != existingStock) {
        throw Problem.conflict("库存已变化，请重新打开菜品编辑");
      }
      long highestHold = op.sql().need("库存",
          """
          SELECT COALESCE(MAX(h.amount),0) AS max_hold FROM (
            SELECT SUM(quantity) AS amount FROM stock_hold
            WHERE product_id = ? AND released = 0 AND service_day > ?
            GROUP BY service_day
          ) AS h
          """, id, op.today()).number("max_hold");
      Problem.require(futureStock >= highestHold, "预约库存不能低于已占用数量");
      op.sql().exec(
          """
          UPDATE product SET name=?,price=?,future_capacity=?,category=?,description=?,listed=?
          WHERE id=?
          """, name, price, futureStock, category, description, listed ? 1 : 0, id);
    }
    Inventory.setAvailable(op, id, stock);
    op.audit(actor, "保存菜品", id, name + "；售价 " + price + " 分；今日余量 " + stock, "成功");
    return id;
  }

  static String saveShop(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.MERCHANT);
    Sql.Row old = shop(op, actor.shop());
    String hours = params.has("hours") ? params.text("hours", 20) : old.text("hours");
    validateHours(hours);
    int discount = params.integer("discount", 0, 10_000_000, (int) old.number("discount"));
    int threshold = params.integer("threshold", 0, 10_000_000, (int) old.number("threshold"));
    Problem.require(discount <= threshold, "减免金额不能高于满减门槛");
    boolean open = params.flag("open", old.flag("open"));
    boolean reservation = params.flag("reserve", old.flag("reserve"));
    op.sql().exec("UPDATE shop SET hours=?,discount=?,threshold=?,open=?,reserve=? WHERE id=?",
        hours, discount, threshold, open ? 1 : 0, reservation ? 1 : 0, actor.shop());
    op.audit(actor, "保存店铺设置", actor.shop(), "", "成功");
    return actor.shop();
  }

  private static void validateHours(String hours) {
    Problem.require(hours.matches("\\d{2}:\\d{2}-\\d{2}:\\d{2}"), "时间格式示例：06:30-23:00");
    try {
      LocalTime.parse(hours.substring(0, 5));
      LocalTime.parse(hours.substring(6));
    } catch (DateTimeParseException exception) {
      Problem.require(false, "营业时间不合法");
    }
  }

  static Map<String, Object> viewProduct(Operation op, Sql.Row product) throws SQLException {
    return Json.object("id", product.text("id"), "shop", product.text("shop_id"),
        "name", product.text("name"), "price", product.number("price"),
        "stock", Inventory.remaining(op, product, op.today()),
        "futureStock", product.number("future_capacity"), "image", product.text("image"),
        "category", product.text("category"), "desc", product.text("description"),
        "listed", product.flag("listed"));
  }
}
