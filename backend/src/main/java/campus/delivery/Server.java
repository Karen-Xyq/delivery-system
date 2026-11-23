package campus.delivery;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Server implements AutoCloseable {
  private static final int BODY_LIMIT = 64 * 1024;
  private static final int SESSION_LIMIT = 128;
  private static final long SESSION_DURATION = Duration.ofHours(12).toMillis();
  private final HttpServer http;
  private final ExecutorService executor = Executors.newFixedThreadPool(6);
  private final Map<String, Session> sessions = new ConcurrentHashMap<>();
  private final SecureRandom random = new SecureRandom();
  private final DeliveryApplication delivery;

  Server(int port, DeliveryApplication delivery) throws IOException {
    this.delivery = delivery;
    http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 32);
    http.createContext("/", this::serve);
    http.setExecutor(executor);
  }

  void start() {
    http.start();
  }

  int port() {
    return http.getAddress().getPort();
  }

  @Override
  public void close() {
    http.stop(0);
    executor.shutdownNow();
  }

  private void serve(HttpExchange exchange) throws IOException {
    try (exchange) {
      exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
      exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
      try {
        requireLocalHost(exchange);
        String path = exchange.getRequestURI().getPath();
        if (path.startsWith("/api/")) {
          api(exchange, path);
        } else {
          staticFile(exchange, path);
        }
      } catch (Problem problem) {
        respond(exchange, problem.status(),
            Json.object("code", problem.code(), "error", problem.getMessage()));
      } catch (SQLException | RuntimeException exception) {
        System.err.println("Request failed: " + exception.getClass().getSimpleName());
        exception.printStackTrace(System.err);
        respond(exchange, 500, Json.object("code", "INTERNAL", "服务暂时无法处理请求"));
      }
    }
  }

  private void requireLocalHost(HttpExchange exchange) {
    String host = exchange.getRequestHeaders().getFirst("Host");
    boolean valid = ("127.0.0.1:" + port()).equals(host) || ("localhost:" + port()).equals(host)
        || ("10.0.2.2:" + port()).equals(host);
    if (!valid) {
      throw Problem.forbidden();
    }
    String origin = exchange.getRequestHeaders().getFirst("Origin");
    if (origin != null && !("http://" + host).equals(origin)) {
      throw Problem.forbidden();
    }
  }

  private void api(HttpExchange exchange, String path) throws IOException, SQLException {
    switch (path) {
      case "/api/health" -> {
        method(exchange, "GET");
        respond(exchange, 200, Json.object("status", "ok"));
      }
      case "/api/actors" -> {
        method(exchange, "GET");
        respond(exchange, 200, delivery.accounts());
      }
      case "/api/session" -> {
        method(exchange, "POST");
        openSession(exchange);
      }
      case "/api/state" -> {
        method(exchange, "GET");
        respond(exchange, 200, delivery.state(authenticate(exchange)));
      }
      case "/api/order-search" -> {
        method(exchange, "POST");
        respond(exchange, 200, delivery.search(authenticate(exchange), body(exchange)));
      }
      case "/api/action" -> {
        method(exchange, "POST");
        String userId = authenticate(exchange);
        Params body = body(exchange);
        String action = body.required("action", 40, "操作");
        Params params = new Params(Json.asObject(body.values().get("data")));
        respond(exchange, 200, delivery.action(userId, action, params));
      }
      default -> throw Problem.missing("接口");
    }
  }

  private void openSession(HttpExchange exchange) throws IOException, SQLException {
    String actor = body(exchange).required("actor", 80, "角色编号");
    Map<String, Object> state = delivery.state(actor);
    String token = issue(actor, bearer(exchange));
    respond(exchange, 200, Json.object("token", token, "state", state));
  }

  private synchronized String issue(String actor, String previous) {
    long now = System.currentTimeMillis();
    sessions.entrySet().removeIf(entry -> entry.getValue().expires() <= now);
    if (previous != null) {
      sessions.remove(previous);
    }
    if (sessions.size() >= SESSION_LIMIT) {
      String oldest = sessions.entrySet().stream()
          .min(Map.Entry.comparingByValue(Comparator.comparingLong(Session::expires)))
          .orElseThrow().getKey();
      sessions.remove(oldest);
    }
    byte[] secret = new byte[32];
    random.nextBytes(secret);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    sessions.put(token, new Session(actor, now + SESSION_DURATION));
    return token;
  }

  private static String bearer(HttpExchange exchange) {
    String auth = exchange.getRequestHeaders().getFirst("Authorization");
    return auth != null && auth.startsWith("Bearer ") && auth.length() == 50
        ? auth.substring(7) : null;
  }

  private String authenticate(HttpExchange exchange) {
    String token = bearer(exchange);
    Session found = token == null ? null : sessions.get(token);
    if (found == null || found.expires() <= System.currentTimeMillis()) {
      throw new Problem(401, "SESSION_EXPIRED", "演示会话已结束，请重新选择身份");
    }
    return found.actor();
  }

  private static Params body(HttpExchange exchange) throws IOException {
    String type = exchange.getRequestHeaders().getFirst("Content-Type");
    if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
      throw new Problem(415, "CONTENT_TYPE", "请求需要 application/json");
    }
    byte[] bytes = exchange.getRequestBody().readNBytes(BODY_LIMIT + 1);
    if (bytes.length > BODY_LIMIT) {
      throw new Problem(413, "BODY_LIMIT", "请求内容过大");
    }
    return new Params(Json.parseObject(new String(bytes, StandardCharsets.UTF_8)));
  }

  private static void method(HttpExchange exchange, String expected) {
    if (!expected.equals(exchange.getRequestMethod())) {
      exchange.getResponseHeaders().set("Allow", expected);
      throw new Problem(405, "METHOD_NOT_ALLOWED", "该接口需要 " + expected);
    }
  }

  private void staticFile(HttpExchange exchange, String path) throws IOException {
    method(exchange, "GET");
    String relative = "/".equals(path) ? "index.html" : path.substring(1);
    if (!relative.matches("(index\\.html|(css|font|image|js)/[A-Za-z0-9_.-]+)")) {
      throw Problem.missing("页面");
    }
    var asset = Server.class.getResource("/web/" + relative);
    if (asset == null) {
      throw Problem.missing("页面");
    }
    var connection = asset.openConnection();
    long length = Math.max(0, connection.getContentLengthLong());
    String filename = relative.toLowerCase(Locale.ROOT);
    exchange.getResponseHeaders().set("Content-Type", mime(filename));
    String cacheControl = filename.endsWith(".html") || filename.endsWith(".js")
        ? "no-cache" : "public, max-age=3600";
    exchange.getResponseHeaders().set("Cache-Control", cacheControl);
    try (var input = connection.getInputStream()) {
      exchange.sendResponseHeaders(200, length);
      try (var body = exchange.getResponseBody()) {
        input.transferTo(body);
      }
    }
  }

  private static String mime(String name) {
    String suffix = name.substring(name.lastIndexOf('.') + 1);
    return switch (suffix) {
      case "html" -> "text/html; charset=utf-8";
      case "js" -> "text/javascript; charset=utf-8";
      case "css" -> "text/css; charset=utf-8";
      case "png" -> "image/png";
      case "jpg", "jpeg" -> "image/jpeg";
      case "svg" -> "image/svg+xml";
      case "ttf" -> "font/ttf";
      case "otf" -> "font/otf";
      default -> "application/octet-stream";
    };
  }

  private static void respond(HttpExchange exchange, int status, Object payload)
      throws IOException {
    byte[] bytes = Json.stringify(payload).getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var body = exchange.getResponseBody()) {
      body.write(bytes);
    }
  }

  private record Session(String actor, long expires) {}
}
