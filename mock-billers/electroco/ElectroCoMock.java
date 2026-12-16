import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small ElectroCo for tests and the demo: REST with JSON, no libraries.
 *
 * <p>GET /bills/{meter}: the bill of a meter (a meter that starts with 9 is unknown).
 * POST /payments: pays a bill; the same reference gives the same receipt.
 * GET /payments/{reference}: asks again about a payment.
 * POST /admin/mode with {"mode": "..."} makes it fail on purpose:
 * ok, slow (answers after 12 seconds), refuse, error (500) or lost (takes the money, answers 500).
 */
public class ElectroCoMock {

  private static final Set<String> MODES = Set.of("ok", "slow", "refuse", "error", "lost");
  private static final Map<String, String> RECEIPTS = new ConcurrentHashMap<>();
  private static final AtomicInteger COUNTER = new AtomicInteger(1000);
  private static volatile String mode = "ok";

  public static void main(String[] args) throws IOException {
    int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9101"));
    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext("/", ElectroCoMock::route);
    server.setExecutor(Executors.newCachedThreadPool());
    server.start();
    System.out.println("ElectroCo mock listening on " + port);
  }

  private static void route(HttpExchange exchange) throws IOException {
    String method = exchange.getRequestMethod();
    String path = exchange.getRequestURI().getPath();
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    try {
      if (path.equals("/health")) {
        send(exchange, 200, "{\"status\":\"UP\"}");
      } else if (path.equals("/admin/mode") && method.equals("POST")) {
        setMode(exchange, body);
      } else if (path.equals("/admin/mode")) {
        send(exchange, 200, "{\"mode\":\"" + mode + "\"}");
      } else if (path.startsWith("/bills/") && method.equals("GET")) {
        bill(exchange, path.substring("/bills/".length()));
      } else if (path.equals("/payments") && method.equals("POST")) {
        pay(exchange, body);
      } else if (path.startsWith("/payments/") && method.equals("GET")) {
        ask(exchange, path.substring("/payments/".length()));
      } else {
        send(exchange, 404, "{\"error\":\"NOT_FOUND\"}");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void setMode(HttpExchange exchange, String body) throws IOException {
    String wanted = field(body, "mode");
    if (wanted == null || !MODES.contains(wanted)) {
      send(exchange, 400, "{\"error\":\"BAD_MODE\"}");
      return;
    }
    mode = wanted;
    send(exchange, 200, "{\"mode\":\"" + mode + "\"}");
  }

  private static void bill(HttpExchange exchange, String meter) throws IOException {
    if (meter.startsWith("9")) {
      send(exchange, 404, "{\"error\":\"INVALID_METER\"}");
    } else {
      send(exchange, 200, "{\"meterNumber\":\"" + meter + "\",\"amountDue\":350.00}");
    }
  }

  private static void pay(HttpExchange exchange, String body)
      throws IOException, InterruptedException {
    String reference = field(body, "reference");
    String meter = field(body, "meterNumber");
    if (reference == null || meter == null) {
      send(exchange, 400, "{\"error\":\"BAD_REQUEST\"}");
    } else if (meter.startsWith("9")) {
      send(exchange, 422, "{\"error\":\"INVALID_METER\"}");
    } else if (mode.equals("refuse")) {
      send(exchange, 422, "{\"error\":\"NOT_ACCEPTED\"}");
    } else if (mode.equals("error")) {
      send(exchange, 500, "{\"error\":\"SERVER_ERROR\"}");
    } else {
      if (mode.equals("slow")) {
        Thread.sleep(12_000);
      }
      String receipt = RECEIPTS.computeIfAbsent(reference, r -> "EC-" + COUNTER.incrementAndGet());
      if (mode.equals("lost")) {
        send(exchange, 500, "{\"error\":\"SERVER_ERROR\"}");
      } else {
        send(exchange, 200, "{\"status\":\"PAID\",\"receipt\":\"" + receipt + "\"}");
      }
    }
  }

  private static void ask(HttpExchange exchange, String reference) throws IOException {
    String receipt = RECEIPTS.get(reference);
    if (receipt == null) {
      send(exchange, 404, "{\"error\":\"UNKNOWN_PAYMENT\"}");
    } else {
      send(exchange, 200, "{\"status\":\"PAID\",\"receipt\":\"" + receipt + "\"}");
    }
  }

  private static String field(String json, String name) {
    Matcher matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*\"?([^\",}\\s]+)\"?").matcher(json);
    return matcher.find() ? matcher.group(1) : null;
  }

  private static void send(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
