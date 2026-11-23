package campus.delivery;

final class Problem extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final int status;
  private final String code;

  Problem(int status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  int status() {
    return status;
  }

  String code() {
    return code;
  }

  static void require(boolean condition, String message) {
    if (!condition) {
      throw new Problem(400, "VALIDATION", message);
    }
  }

  static Problem forbidden() {
    return new Problem(403, "FORBIDDEN", "当前账号无权执行此操作");
  }

  static Problem missing(String label) {
    return new Problem(404, "NOT_FOUND", label + "不存在或已删除");
  }

  static Problem conflict(String message) {
    return new Problem(409, "CONFLICT", message);
  }
}
