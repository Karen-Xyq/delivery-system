package campus.delivery;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;

/** Standalone unit tests for the HTTP JSON parser. */
public final class JsonParserTest {
  private JsonParserTest() {}

  public static void main(String[] args) {
    expectParsed("01 empty object", " \n{}\t", Map.of());
    expectParsed("02 nested object and array",
      "{\"data\":{\"flags\":[true,false,null]}}",
      Map.of("data", Map.of("flags", Arrays.asList(true, false, null))));
    expectParsed("03 escaped text",
      "{\"text\":\"\\u4E2D\\n\"}", Map.of("text", "中\n"));
    expectParsed("04 exact large integer",
      "{\"n\":9007199254740993}", Map.of("n", new BigDecimal("9007199254740993")));
    expectParsed("05 scientific notation",
      "{\"n\":-1.25e2}", Map.of("n", new BigDecimal("-125")));

    String maxLengthNumber = "9".repeat(80);
    expectParsed("06 number at the 80-character limit",
      "{\"n\":" + maxLengthNumber + "}", Map.of("n", new BigDecimal(maxLengthNumber)));

    expectInvalid("07 duplicate key", "{\"a\":1,\"a\":2}");
    expectInvalid("08 trailing content", "{}{}");
    expectInvalid("09 leading zero", "{\"n\":01}");
    expectInvalid("10 missing digits after decimal point", "{\"n\":1.}");
    expectInvalid("11 number beyond the 80-character limit",
      "{\"n\":" + maxLengthNumber + "9}");
    expectInvalid("12 unknown string escape", "{\"text\":\"\\q\"}");

    System.out.println("PASS: all 12 Json.parseObject unit tests");
  }

  private static void expectParsed(String label, String input, Map<String, Object> expected) {
    Map<String, Object> actual = Json.parseObject(input);
    if (!Objects.equals(expected, actual)) {
      throw new AssertionError(label + ": expected " + expected + ", got " + actual);
    }
    System.out.println("PASS " + label);
  }

  private static void expectInvalid(String label, String input) {
    try {
      Json.parseObject(input);
      throw new AssertionError(label + ": expected INVALID_JSON");
    } catch (Problem problem) {
      if (problem.status() != 400 || !"INVALID_JSON".equals(problem.code())) {
        throw new AssertionError(label + ": expected 400 INVALID_JSON, got "
          + problem.status() + " " + problem.code(), problem);
      }
    }
    System.out.println("PASS " + label);
  }
}
