package campus.delivery;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class OrderSearch {
  private OrderSearch() {}

  static List<Map<String, Object>> find(Operation op, Actor actor, Params params)
      throws SQLException {
    if (!actor.is(Actor.CUSTOMER) && !actor.is(Actor.ADMIN)) {
      throw Problem.forbidden();
    }
    Long from = boundary(params.text("start", 10), false);
    Long to = boundary(params.text("end", 10), true);
    int minimum = params.integer("min", 0, Integer.MAX_VALUE, 0);
    int maximum = params.integer("max", 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
    Problem.require(minimum <= maximum && (from == null || to == null || from < to),
        "筛选范围起点不能超过终点");
    String keyword = params.text("keyword", 80);
    String status = params.text("status", 20);
    String owner = actor.is(Actor.CUSTOMER) ? actor.id() : null;
    List<Map<String, Object>> result = new ArrayList<>();
    for (Sql.Row order : op.sql().rows(
        """
        SELECT h.* FROM order_header h
        WHERE (? IS NULL OR h.owner=?) AND h.total BETWEEN ? AND ?
          AND (? IS NULL OR h.created>=?) AND (? IS NULL OR h.created<?)
          AND (instr(lower(h.id),lower(?))>0 OR EXISTS (
            SELECT 1 FROM shop_order s WHERE s.order_id=h.id AND instr(s.shop_name,?)>0))
        ORDER BY h.created DESC,h.rowid DESC
        """, owner, owner, minimum, maximum, from, from, to, to, keyword, keyword)) {
      Map<String, Object> view = Views.orderView(op, actor, order);
      if (status.isEmpty() || "全部".equals(status) || status.equals(view.get("status"))) {
        result.add(view);
      }
    }
    return result;
  }

  private static Long boundary(String value, boolean exclusive) {
    if (value.isEmpty()) {
      return null;
    }
    try {
      LocalDate date = LocalDate.parse(value);
      if (exclusive) {
        date = date.plusDays(1);
      }
      return date.atStartOfDay(Operation.CAMPUS_ZONE).toInstant().toEpochMilli();
    } catch (DateTimeParseException exception) {
      throw new Problem(400, "BAD_DATE", "请输入有效的筛选日期");
    }
  }
}
