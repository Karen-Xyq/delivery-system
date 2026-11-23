package campus.delivery;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.LinkedHashMap;
import java.util.Map;

final class Reporting {
  private Reporting() {}

  static Map<String, Object> statistics(Operation op, Actor actor) throws SQLException {
    if (!actor.is(Actor.MERCHANT) && !actor.is(Actor.ADMIN)) {
      return Map.of();
    }
    LocalDate day = Operation.date(op.now());
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("今日", forPeriod(op, actor, day));
    LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    result.put("本周", forPeriod(op, actor, weekStart));
    result.put("本月", forPeriod(op, actor, day.withDayOfMonth(1)));
    return result;
  }

  private static Map<String, Object> forPeriod(Operation op, Actor actor, LocalDate date)
      throws SQLException {
    long start = date.atStartOfDay(Operation.CAMPUS_ZONE).toInstant().toEpochMilli();
    String shop = actor.shop();
    Sql.Row completed = op.sql().need("完成统计",
        """
        SELECT COUNT(*) AS count, COALESCE(SUM(goods-discount),0) AS revenue FROM shop_order
        WHERE status='COMPLETE' AND completed_at>=? AND (? IS NULL OR shop_id=?)
        """, start, shop, shop);
    Sql.Row pending = op.sql().need("待完成统计",
        """
        SELECT COUNT(*) AS count FROM shop_order
        WHERE status NOT IN ('UNPAID','COMPLETE','REJECTED','CANCELLED')
          AND (? IS NULL OR shop_id=?)
        """, shop, shop);
    Sql.Row refunds = op.sql().need("退款统计",
        """
        SELECT COALESCE(SUM(r.amount),0) AS amount FROM refund r
          JOIN shop_order s ON s.id=r.sub_id
        WHERE r.status='SUCCESS' AND r.processed>=? AND (? IS NULL OR s.shop_id=?)
        """, start, shop, shop);
    var products = op.sql().rows(
        """
        SELECT i.product_id AS id, i.name, i.image, i.price, SUM(i.quantity) AS qty
        FROM order_line i JOIN shop_order s ON s.id=i.sub_id
        WHERE s.status='COMPLETE' AND s.completed_at>=? AND (? IS NULL OR s.shop_id=?)
        GROUP BY i.product_id,i.name,i.image,i.price ORDER BY qty DESC, i.product_id
        """, start, shop, shop).stream().map(Sql.Row::output).toList();
    return Json.object("completed", completed.number("count"),
        "revenue", completed.number("revenue"), "pending", pending.number("count"),
        "refunds", refunds.number("amount"), "products", products);
  }
}
