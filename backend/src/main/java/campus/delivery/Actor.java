package campus.delivery;

import java.sql.SQLException;

record Actor(String id, String name, String role, String shop) {
  static final String CUSTOMER = "customer";
  static final String MERCHANT = "merchant";
  static final String RIDER = "rider";
  static final String ADMIN = "admin";

  static Actor authenticate(Sql sql, String id) throws SQLException {
    var row = sql.first("SELECT id, name, role, shop_id, active FROM account WHERE id = ?", id);
    if (row == null || !row.flag("active")) {
      throw new Problem(401, "ACCOUNT_UNAVAILABLE", "演示账号不存在或已停用");
    }
    return new Actor(id, row.text("name"), row.text("role"), row.text("shop_id"));
  }

  boolean is(String desired) {
    return role.equals(desired);
  }

  void require(String desired) {
    if (!is(desired)) {
      throw Problem.forbidden();
    }
  }

  void checkShop(String shopId) {
    require(MERCHANT);
    if (!shopId.equals(shop)) {
      throw Problem.forbidden();
    }
  }

  void checkOwner(String owner) {
    require(CUSTOMER);
    if (!id.equals(owner)) {
      throw Problem.forbidden();
    }
  }
}
