import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Standalone asynchronous TopUpNet simulator for local development. */
public class TopUpNetMock {
  private static final Map<String, Payment> payments = new ConcurrentHashMap<>();
  private static final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
  private static final HttpClient client = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(5)).build();
  private static final Set<String> modes = Set.of("ok", "fail", "duplicate", "no-callback");
  private static final long delay = Long.parseLong(
      System.getenv().getOrDefault("CALLBACK_DELAY_SECONDS", "120"));
  private static final String callbackUrl = System.getenv().getOrDefault("CALLBACK_URL",
      "http://localhost:8080/api/callbacks/topupnet");
  private static final String secret = System.getenv().getOrDefault("TOPUPNET_CALLBACK_SECRET", "");
  private static volatile String mode = "ok";

  public static void main(String[] args) throws IOException {
    if (secret.isBlank() || delay < 0) {
      throw new IllegalArgumentException("Set TOPUPNET_CALLBACK_SECRET and a nonnegative delay");
    }
    int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9103"));
    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext("/", TopUpNetMock::route);
    server.setExecutor(Executors.newCachedThreadPool());
    server.start();
    System.out.println("TopUpNet mock listening on " + port);
  }

  private static void route(HttpExchange exchange) throws IOException {
    try {
      String path = exchange.getRequestURI().getPath();
      String method = exchange.getRequestMethod();
      if (path.equals("/health") && method.equals("GET")) {
        send(exchange, 200, "{\"status\":\"UP\"}");
      } else if (path.equals("/admin/mode") && method.equals("POST")) {
        String wanted = field(body(exchange), "mode");
        if (wanted == null || !modes.contains(wanted)) {
          send(exchange, 400, "{\"error\":\"BAD_MODE\"}");
        } else {
          mode = wanted;
          send(exchange, 200, "{\"mode\":\"" + wanted + "\"}");
        }
      } else if (path.equals("/payments") && method.equals("POST")) {
        pay(exchange);
      } else if (path.startsWith("/payments/") && method.equals("GET")) {
        Payment payment = payments.get(path.substring("/payments/".length()));
        if (payment == null) {
          send(exchange, 404, "{\"error\":\"UNKNOWN_PAYMENT\"}");
        } else {
          send(exchange, 200, payment.reply());
        }
      } else {
        send(exchange, 404, "{\"error\":\"NOT_FOUND\"}");
      }
    } finally {
      exchange.close();
    }
  }

  private static void pay(HttpExchange exchange) throws IOException {
    String json = body(exchange);
    String reference = field(json, "reference");
    String phone = field(json, "phoneNumber");
    String rawAmount = field(json, "amount");
    BigDecimal amount;
    try {
      amount = new BigDecimal(rawAmount);
    } catch (RuntimeException e) {
      send(exchange, 400, "{\"error\":\"BAD_AMOUNT\"}");
      return;
    }
    if (reference == null || !reference.matches("[A-Za-z0-9_-]{1,100}")
        || phone == null || !phone.matches("01[0-9]{9}") || amount.signum() <= 0
        || amount.scale() > 2) {
      send(exchange, 400, "{\"error\":\"BAD_REQUEST\"}");
      return;
    }
    Payment candidate = new Payment(reference, phone, amount, mode);
    Payment existing = payments.putIfAbsent(reference, candidate);
    if (existing != null) {
      if (!existing.phone.equals(phone) || existing.amount.compareTo(amount) != 0) {
        send(exchange, 409, "{\"error\":\"REFERENCE_CONFLICT\"}");
      } else {
        send(exchange, 202, existing.accepted());
      }
      return;
    }
    send(exchange, 202, candidate.accepted());
    scheduler.schedule(() -> finish(candidate), delay, TimeUnit.SECONDS);
  }

  private static void finish(Payment payment) {
    payment.status = payment.mode.equals("fail") ? "failed" : "success";
    if (!payment.mode.equals("no-callback")) {
      callback(payment);
      if (payment.mode.equals("duplicate")) {
        scheduler.schedule(() -> callback(payment), 1, TimeUnit.SECONDS);
      }
    }
  }

  private static void callback(Payment payment) {
    try {
      String json = "{\"reference\":\"" + payment.reference + "\"," + payment.reply().substring(1);
      byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      HttpRequest request = HttpRequest.newBuilder(URI.create(callbackUrl))
          .timeout(Duration.ofSeconds(10))
          .header("Content-Type", "application/json")
          .header("X-TopUpNet-Signature", HexFormat.of().formatHex(mac.doFinal(bytes)))
          .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
      int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
      System.out.println("Callback " + payment.reference + ": HTTP " + status);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      System.err.println("Callback failed for " + payment.reference + ": " + e);
    }
  }

  private static String body(HttpExchange exchange) throws IOException {
    return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
  }

  private static String field(String json, String name) {
    Matcher matcher = Pattern.compile("\"" + name + "\"\\s*:\\s*(?:\"([^\"]*)\"|([^,}\\s]+))")
        .matcher(json);
    return matcher.find() ? (matcher.group(1) != null ? matcher.group(1) : matcher.group(2)) : null;
  }

  private static void send(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  /** In-memory mock payment, keyed by PayLink reference. */
  private static class Payment {
    final String reference;
    final String phone;
    final BigDecimal amount;
    final String mode;
    final String receipt = "TU-" + UUID.randomUUID();
    volatile String status = "accepted";

    Payment(String reference, String phone, BigDecimal amount, String mode) {
      this.reference = reference;
      this.phone = phone;
      this.amount = amount;
      this.mode = mode;
    }

    String accepted() {
      return "{\"status\":\"accepted\",\"billerReference\":\"" + receipt + "\"}";
    }

    String reply() {
      String current = status;
      return switch (current) {
        case "success" -> "{\"status\":\"success\",\"billerReference\":\"" + receipt + "\"}";
        case "failed" -> "{\"status\":\"failed\",\"reason\":\"mobile recharge rejected\"}";
        default -> accepted();
      };
    }
  }
}
