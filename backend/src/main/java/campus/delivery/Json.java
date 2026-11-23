package campus.delivery;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON values used by the HTTP contract. */
final class Json {
  private Json() {}

  static Map<String, Object> object(Object... pairs) {
    Map<String, Object> values = new LinkedHashMap<>();
    for (int index = 0; index < pairs.length; index += 2) {
      values.put((String) pairs[index], pairs[index + 1]);
    }
    return values;
  }

  static Map<String, Object> parseObject(String text) {
    Parser parser = new Parser(text);
    Object result = parser.value(0);
    parser.space();
    if (!parser.atEnd()) {
      throw parser.invalid();
    }
    return asObject(result);
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> asObject(Object value) {
    Problem.require(value instanceof Map<?, ?>, "需要 JSON 对象");
    return (Map<String, Object>) value;
  }

  static String stringify(Object value) {
    StringBuilder output = new StringBuilder();
    try {
      write(output, value);
    } catch (IOException impossible) {
      throw new AssertionError(impossible);
    }
    return output.toString();
  }

  private static void write(Appendable output, Object value) throws IOException {
    if (value == null) {
      output.append("null");
    } else if (value instanceof String string) {
      writeString(output, string);
    } else if (value instanceof Number || value instanceof Boolean) {
      output.append(value.toString());
    } else if (value instanceof Map<?, ?> entries) {
      output.append('{');
      boolean first = true;
      for (var entry : entries.entrySet()) {
        if (!first) {
          output.append(',');
        }
        writeString(output, (String) entry.getKey());
        output.append(':');
        write(output, entry.getValue());
        first = false;
      }
      output.append('}');
    } else if (value instanceof Iterable<?> entries) {
      output.append('[');
      boolean first = true;
      for (Object entry : entries) {
        if (!first) {
          output.append(',');
        }
        write(output, entry);
        first = false;
      }
      output.append(']');
    } else {
      throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass());
    }
  }

  private static void writeString(Appendable output, String text) throws IOException {
    output.append('"');
    for (int index = 0; index < text.length(); index++) {
      char character = text.charAt(index);
      switch (character) {
        case '"' -> output.append("\\\"");
        case '\\' -> output.append("\\\\");
        case '\n' -> output.append("\\n");
        case '\r' -> output.append("\\r");
        case '\t' -> output.append("\\t");
        default -> {
          if (character < 32 || Character.isSurrogate(character)) {
            output.append(String.format("\\u%04x", (int) character));
          } else {
            output.append(character);
          }
        }
      }
    }
    output.append('"');
  }

  private static final class Parser {
    private final String text;
    private int cursor;

    Parser(String text) {
      this.text = text;
    }

    Object value(int depth) {
      space();
      if (depth > 30 || atEnd()) {
        throw invalid();
      }
      return switch (text.charAt(cursor)) {
        case '{' -> objectValue(depth + 1);
        case '[' -> array(depth + 1);
        case '"' -> string();
        case 't' -> literal("true", true);
        case 'f' -> literal("false", false);
        case 'n' -> literal("null", null);
        default -> number();
      };
    }

    private Map<String, Object> objectValue(int depth) {
      require('{');
      Map<String, Object> values = new LinkedHashMap<>();
      if (consume('}')) {
        return values;
      }
      do {
        space();
        String key = string();
        if (values.containsKey(key)) {
          throw invalid();
        }
        require(':');
        values.put(key, value(depth));
      } while (consume(','));
      require('}');
      return values;
    }

    private List<Object> array(int depth) {
      require('[');
      List<Object> values = new ArrayList<>();
      if (consume(']')) {
        return values;
      }
      do {
        values.add(value(depth));
      } while (consume(','));
      require(']');
      return values;
    }

    private String string() {
      if (atEnd() || text.charAt(cursor++) != '"') {
        throw invalid();
      }
      StringBuilder value = new StringBuilder();
      while (!atEnd()) {
        char character = text.charAt(cursor++);
        if (character == '"') {
          return value.toString();
        }
        if (character == '\\') {
          value.append(escaped());
        } else if (character < 32) {
          throw invalid();
        } else {
          value.append(character);
        }
      }
      throw invalid();
    }

    private char escaped() {
      if (atEnd()) {
        throw invalid();
      }
      return switch (text.charAt(cursor++)) {
        case '"' -> '"';
        case '\\' -> '\\';
        case '/' -> '/';
        case 'b' -> '\b';
        case 'f' -> '\f';
        case 'n' -> '\n';
        case 'r' -> '\r';
        case 't' -> '\t';
        case 'u' -> unicode();
        default -> throw invalid();
      };
    }

    private char unicode() {
      if (cursor + 4 > text.length()) {
        throw invalid();
      }
      int code = 0;
      for (int index = 0; index < 4; index++) {
        int digit = Character.digit(text.charAt(cursor++), 16);
        if (digit < 0) {
          throw invalid();
        }
        code = code * 16 + digit;
      }
      return (char) code;
    }

    private Object number() {
      final int start = cursor;
      take('-');
      if (!take('0')) {
        digits();
      }
      if (take('.')) {
        digits();
      }
      if (take('e') || take('E')) {
        if (!take('+')) {
          take('-');
        }
        digits();
      }
      String token = text.substring(start, cursor);
      if (token.length() > 80) {
        throw invalid();
      }
      try {
        return new BigDecimal(token);
      } catch (NumberFormatException exception) {
        throw invalid();
      }
    }

    private void digits() {
      int start = cursor;
      while (!atEnd() && text.charAt(cursor) >= '0' && text.charAt(cursor) <= '9') {
        cursor++;
      }
      if (start == cursor) {
        throw invalid();
      }
    }

    private Object literal(String token, Object value) {
      if (!text.startsWith(token, cursor)) {
        throw invalid();
      }
      cursor += token.length();
      return value;
    }

    private boolean take(char target) {
      if (!atEnd() && text.charAt(cursor) == target) {
        cursor++;
        return true;
      }
      return false;
    }

    private boolean consume(char target) {
      space();
      return take(target);
    }

    private void require(char target) {
      if (!consume(target)) {
        throw invalid();
      }
    }

    private void space() {
      while (!atEnd() && " \t\r\n".indexOf(text.charAt(cursor)) >= 0) {
        cursor++;
      }
    }

    private boolean atEnd() {
      return cursor == text.length();
    }

    private Problem invalid() {
      return new Problem(400, "INVALID_JSON", "JSON 格式不正确（位置 " + cursor + "）");
    }
  }
}
