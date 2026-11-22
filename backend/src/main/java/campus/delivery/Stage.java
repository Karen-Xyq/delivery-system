package campus.delivery;

import java.util.Collection;
import java.util.List;
import java.util.Set;

enum Stage {
  UNPAID("待支付"), AWAITING("待接单"), PREPARING("制作中"), READY("待取餐"),
  ON_ROUTE("配送中"), DELIVERED("已送达"), PICKED_UP("已取餐"), COMPLETE("已完成"),
  CANCELLED("已取消"), REJECTED("拒单"), EXCEPTION("异常");

  private static final Set<Stage> TERMINAL = Set.of(COMPLETE, CANCELLED, REJECTED);
  private static final List<Stage> PROGRESS =
      List.of(UNPAID, AWAITING, PREPARING, READY, ON_ROUTE, PICKED_UP, DELIVERED);
  private final String label;

  Stage(String label) {
    this.label = label;
  }

  String label() {
    return label;
  }

  static Stage of(Sql.Row row) {
    return valueOf(row.text("status"));
  }

  void require(Stage expected) {
    if (this != expected) {
      throw Problem.conflict("当前为" + label + "，此操作要求" + expected.label);
    }
  }

  static String summary(Collection<Stage> states) {
    if (states.isEmpty()) {
      return "";
    }
    if (states.stream().allMatch(state -> state == COMPLETE)) {
      return COMPLETE.label;
    }
    if (states.stream().allMatch(state -> state == CANCELLED)) {
      return CANCELLED.label;
    }
    if (states.stream().allMatch(state -> state == REJECTED)) {
      return REJECTED.label;
    }
    if (states.contains(EXCEPTION)) {
      return EXCEPTION.label;
    }
    if (states.stream().allMatch(TERMINAL::contains)
        || states.contains(REJECTED) || states.contains(CANCELLED)) {
      return "部分终止";
    }
    return PROGRESS.stream().filter(states::contains).findFirst().orElse(UNPAID).label;
  }
}
