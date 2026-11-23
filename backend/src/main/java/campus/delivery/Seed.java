package campus.delivery;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

final class Seed {
  private Seed() {}

  static void load(Sql sql, String json) throws SQLException {
    Map<String, Object> sample = Json.parseObject(json);
    for (Params shop : entries(sample, "shops")) {
      addShop(sql, shop);
    }
    for (Params user : entries(sample, "users")) {
      String shopId = user.text("shop", 80);
      sql.exec("INSERT INTO account (id, name, role, shop_id, active) VALUES (?,?,?,?,1)",
          user.id(), user.text("name", 100), user.text("role", 20),
          shopId.isEmpty() ? null : shopId);
    }
    for (Params product : entries(sample, "products")) {
      addProduct(sql, product);
    }
    for (Params address : entries(sample, "addresses")) {
      sql.exec(
          """
          INSERT INTO address_book (id, owner, name, phone, detail, note) VALUES (?,?,?,?,?,?)
          """,
          address.id(), address.text("owner", 80), address.text("name", 30),
          address.text("phone", 11), address.text("detail", 200), address.text("note", 200));
    }
    sql.exec("INSERT INTO account (id,name,role,active) VALUES ('C0002','陈同学','customer',1)");
  }

  private static void addShop(Sql sql, Params shop) throws SQLException {
    sql.exec(
        """
        INSERT INTO shop (id,name,rating,sales,distance,fee,minimum,open,reserve,hours,
          discount,threshold,category,image,address,description)
        VALUES (?,?,?,?,?,?,?,1,1,?,?,?,?,?,?,?)
        """, shop.id(), shop.text("name", 100), shop.values().get("rating"),
        shop.values().get("sales"), shop.values().get("distance"), shop.values().get("fee"),
        shop.values().get("min"), shop.text("hours", 20), shop.values().get("discount"),
        shop.values().get("threshold"), shop.text("category", 60), shop.text("image", 160),
        shop.text("address", 200), shop.text("desc", 200));
  }

  private static void addProduct(Sql sql, Params product) throws SQLException {
    sql.exec(
        """
        INSERT INTO product (id,shop_id,name,price,daily_capacity,future_capacity,
          category,description,image,listed)
        VALUES (?,?,?,?,?,?,?,?,?,1)
        """, product.id(), product.text("shop", 80), product.text("name", 60),
        product.values().get("price"), product.values().get("stock"),
        product.values().get("futureStock"), product.text("category", 60),
        product.text("desc", 200), product.text("image", 160));
  }

  private static List<Params> entries(Map<String, Object> sample, String key) {
    return ((List<?>) sample.get(key)).stream().map(Json::asObject).map(Params::new).toList();
  }
}
