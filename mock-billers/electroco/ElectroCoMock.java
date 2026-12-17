import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Signed version two mock. Health and mode controls are local operational endpoints. */
public class ElectroCoMock {
  private static final Set<String> MODES = Set.of("ok", "slow", "refuse", "error", "lost");
  private static final Map<String, String> RECEIPTS = new ConcurrentHashMap<>();
  private static final AtomicInteger COUNTER = new AtomicInteger(1000);
  private static volatile String mode = "ok";
  private static String secret;

  public static void main(String[] args) throws IOException {
    secret = System.getenv().getOrDefault("ELECTROCO_SIGNING_SECRET", "");
    if (secret.isBlank()) {
      throw new IllegalArgumentException("Set ELECTROCO_SIGNING_SECRET");
    }
    int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9101"));
    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext("/", ElectroCoMock::route);
    server.setExecutor(Executors.newCachedThreadPool());
    server.start();
    System.out.println("ElectroCo v2 mock listening on " + port);
  }

  private static void route(HttpExchange exchange) throws IOException {
    try (exchange) {
      String method = exchange.getRequestMethod();
      String path = exchange.getRequestURI().getPath();
      byte[] bytes = exchange.getRequestBody().readAllBytes();
      String body = new String(bytes, StandardCharsets.UTF_8);
      if (path.equals("/health") && method.equals("GET")) {
        send(exchange, 200, "{\"status\":\"UP\"}");
      } else if (path.equals("/admin/mode") && method.equals("POST")) {
        String wanted = field(body, "mode");
        if (wanted == null || !MODES.contains(wanted)) {
          send(exchange, 400, "{\"error\":\"BAD_MODE\"}");
        } else {
          mode = wanted;
          send(exchange, 200, "{\"mode\":\"" + mode + "\"}");
        }
      } else if (path.equals("/admin/mode") && method.equals("GET")) {
        send(exchange, 200, "{\"mode\":\"" + mode + "\"}");
      } else if (!validSignature(exchange, bytes)) {
        send(exchange, 401, "{\"error\":\"INVALID_SIGNATURE\"}");
      } else if (path.startsWith("/bills/") && method.equals("GET")) {
        String meter = path.substring("/bills/".length());
        if (!meter.matches("[0-9]{6,12}") || meter.startsWith("9")) {
          send(exchange, 404, "{\"error\":\"INVALID_METER\"}");
        } else {
          send(exchange, 200, "{\"meter_id\":\"" + meter + "\",\"amount_due_piasters\":35000}");
        }
      } else if (path.equals("/payments") && method.equals("POST")) {
        pay(exchange, body);
      } else if (path.startsWith("/payments/") && method.equals("GET")) {
        String receipt = RECEIPTS.get(path.substring("/payments/".length()));
        if (receipt == null) {
          send(exchange, 404, "{\"error\":\"UNKNOWN_PAYMENT\"}");
        } else {
          paid(exchange, receipt);
        }
      } else {
        send(exchange, 404, "{\"error\":\"NOT_FOUND\"}");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static boolean validSignature(HttpExchange exchange, byte[] body) {
    String supplied = exchange.getRequestHeaders().getFirst("X-ElectroCo-Signature");
    if (supplied == null || !supplied.matches("[0-9a-fA-F]{64}")) {
      return false;
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String prefix = exchange.getRequestMethod() + "\n" + exchange.getRequestURI() + "\n";
      mac.update(prefix.getBytes(StandardCharsets.UTF_8));
      return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(supplied));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot verify signature", e);
    }
  }

  private static void pay(HttpExchange exchange, String body)
      throws IOException, InterruptedException {
    String reference = field(body, "payment_ref");
    String meter = field(body, "meter_id");
    Matcher amount = Pattern.compile("\"amount_piasters\"\\s*:\\s*([0-9]+)\\s*[,}]")
        .matcher(body);
    if (reference == null || meter == null || !amount.find()
        || new java.math.BigInteger(amount.group(1)).signum() <= 0) {
      send(exchange, 400, "{\"error\":\"BAD_REQUEST\"}");
      return;
    }
    String existing = RECEIPTS.get(reference);
    if (existing != null) {
      paid(exchange, existing);
    } else if (!meter.matches("[0-9]{6,12}") || meter.startsWith("9")) {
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
        paid(exchange, receipt);
      }
    }
  }

  private static String field(String json, String name) {
    Matcher matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
    return matcher.find() ? matcher.group(1) : null;
  }

  private static void paid(HttpExchange exchange, String receipt) throws IOException {
    send(exchange, 200, "{\"status\":\"PAID\",\"receipt_id\":\"" + receipt + "\"}");
  }

  private static void send(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
