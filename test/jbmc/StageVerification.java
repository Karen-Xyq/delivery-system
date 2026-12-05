package campus.delivery;

public final class StageVerification {
  public static void main(String[] args) {
    Stage[] stages = Stage.values();
    for (Stage actual : stages) {
      for (Stage expected : stages) {
        boolean passed;
        try {
          actual.require(expected);
          passed = true;
        } catch (Problem problem) {
          passed = false;
        }
        assert passed == (actual == expected) : "Stage.require 状态校验不符合预期";
      }
    }
  }
}
