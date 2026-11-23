package campus.delivery;

import java.sql.SQLException;

final class Administration {
  private Administration() {}

  static Object account(Operation op, Actor actor, Params params) throws SQLException {
    actor.require(Actor.ADMIN);
    String target = params.id();
    Sql.Row user = op.sql().need("演示账号", "SELECT id,role FROM account WHERE id=?", target);
    if (Actor.ADMIN.equals(user.text("role"))) {
      throw Problem.conflict("管理员演示账号不能停用");
    }
    boolean enabled = params.flag("active", true);
    op.sql().exec("UPDATE account SET active=? WHERE id=?", enabled ? 1 : 0, target);
    op.audit(actor, enabled ? "启用账号" : "停用账号", target, params.reason(), "成功");
    return target;
  }

  static Object readMessages(Operation op, Actor actor) throws SQLException {
    op.sql().exec("UPDATE message SET is_read=1 WHERE recipient=?", actor.id());
    return null;
  }
}
