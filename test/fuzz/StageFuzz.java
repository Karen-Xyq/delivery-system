package campus.delivery;

/** Jazzer target for the order-state precondition. */
public final class StageFuzz {
  private static final Stage[] STAGES = Stage.values();

  private StageFuzz() {}

  public static void fuzzerTestOneInput(byte[] input) {
    if (input.length < 2) {
      return;
    }

    Stage actual = STAGES[Byte.toUnsignedInt(input[0]) % STAGES.length];
    Stage expected = STAGES[Byte.toUnsignedInt(input[1]) % STAGES.length];
    boolean passed;
    try {
      actual.require(expected);
      passed = true;
    } catch (Problem conflict) {
      passed = false;
    }

    if (passed != (actual == expected)) {
      throw new AssertionError("Stage.require mismatch: actual=" + actual.name()
          + ", expected=" + expected.name() + ", passed=" + passed);
    }
  }
}
