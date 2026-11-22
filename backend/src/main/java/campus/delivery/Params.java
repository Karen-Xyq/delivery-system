package campus.delivery;

import java.math.BigDecimal;
import java.util.Map;

record Params(Map<String, Object> values) {
  String text(String key, int maximum) {
    Object raw = values.get(key);
    if (raw == null) {
      return "";
    }
    Problem.require(raw instanceof String, key + " 的格式不正确");
    String value = ((String) raw).strip();
    Problem.require(value.length() <= maximum, key + " 内容太长");
    return value;
  }

  String required(String key, int maximum, String label) {
    String value = text(key, maximum);
    Problem.require(!value.isBlank(), "请填写" + label);
    return value;
  }

  boolean flag(String key, boolean fallback) {
    Object value = values.get(key);
    if (value == null) {
      return fallback;
    }
    Problem.require(value instanceof Boolean, key + " 必须为布尔值");
    return (Boolean) value;
  }

  int integer(String key, int minimum, int maximum) {
    Object value = values.get(key);
    Problem.require(value instanceof Number, key + " 必须为整数");
    try {
      int number = new BigDecimal(value.toString()).intValueExact();
      Problem.require(number >= minimum && number <= maximum, key + " 超出允许范围");
      return number;
    } catch (ArithmeticException | NumberFormatException exception) {
      throw new Problem(400, "VALIDATION", key + " 必须为有效整数");
    }
  }

  int integer(String key, int minimum, int maximum, int fallback) {
    return has(key) ? integer(key, minimum, maximum) : fallback;
  }

  boolean has(String key) {
    return values.get(key) != null;
  }

  String id() {
    return required("id", 80, "编号");
  }

  String subId() {
    return required("sub", 80, "子订单编号");
  }

  String reason() {
    return required("reason", 300, "处理原因");
  }
}
