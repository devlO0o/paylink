import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;

/** Local SOAP-style AquaCo simulator. */
public class AquaCoMock {
  private static final Set<String> MODES = Set.of("ok", "refuse", "error", "slow");
  private static final Map<String, String> RECEIPTS = new ConcurrentHashMap<>();
  private static volatile String mode = "ok";

  public static void main(String[] args) throws IOException {
    int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "9102"));
    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
    server.createContext("/", AquaCoMock::route);
    server.setExecutor(Executors.newCachedThreadPool());
    server.start();
    System.out.println("AquaCo mock listening on " + port);
  }

  private static void route(HttpExchange exchange) throws IOException {
    try (exchange) {
      String path = exchange.getRequestURI().getPath();
      String method = exchange.getRequestMethod();
      if (path.equals("/health") && method.equals("GET")) {
        send(exchange, 200, "<health>UP</health>");
      } else if (path.equals("/admin/mode") && method.equals("POST")) {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        var matcher = java.util.regex.Pattern.compile("\\\"mode\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
            .matcher(body);
        if (matcher.find() && MODES.contains(matcher.group(1))) {
          mode = matcher.group(1);
          send(exchange, 200, "<mode>" + mode + "</mode>");
        } else {
          send(exchange, 400, fault("BAD_MODE"));
        }
      } else if (path.equals("/soap") && method.equals("POST")) {
        pay(exchange);
      } else {
        send(exchange, 404, fault("NOT_FOUND"));
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void pay(HttpExchange exchange) throws IOException, InterruptedException {
    String currentMode = mode;
    Thread.sleep(currentMode.equals("slow") ? 15000 : ThreadLocalRandom.current().nextInt(2000, 4001));
    if (currentMode.equals("error")) {
      send(exchange, 503, fault("UNKNOWN_ERROR"));
      return;
    }
    String account;
    String reference;
    BigDecimal amount;
    try {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setNamespaceAware(true);
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      Document doc = factory.newDocumentBuilder().parse(
          new ByteArrayInputStream(exchange.getRequestBody().readAllBytes()));
      if (doc.getElementsByTagNameNS("urn:aquaco:billing:v1", "PayWaterBillRequest").getLength() != 1) {
        throw new IllegalArgumentException("Invalid operation");
      }
      account = field(doc, "AccountNumber");
      reference = field(doc, "PaymentReference");
      amount = new BigDecimal(field(doc, "Amount"));
      if (reference.isBlank() || amount.signum() <= 0) {
        throw new IllegalArgumentException("Invalid payment");
      }
    } catch (Exception e) {
      send(exchange, 400, fault("BAD_REQUEST"));
      return;
    }
    if (!account.matches("[0-9]{8}") || account.startsWith("9")) {
      send(exchange, 500, fault("INVALID_ACCOUNT"));
    } else if (currentMode.equals("refuse") || amount.compareTo(new BigDecimal("350.00")) > 0) {
      send(exchange, 500, fault("OVERPAYMENT"));
    } else {
      String receipt = RECEIPTS.computeIfAbsent(reference, key -> "AQ-" + UUID.randomUUID());
      send(exchange, 200, envelope("<aq:PayWaterBillResponse><aq:Status>SUCCESS</aq:Status>"
          + "<aq:ReceiptNumber>" + receipt + "</aq:ReceiptNumber></aq:PayWaterBillResponse>"));
    }
  }

  private static String field(Document doc, String name) {
    var nodes = doc.getElementsByTagNameNS("urn:aquaco:billing:v1", name);
    if (nodes.getLength() != 1) {
      throw new IllegalArgumentException("Missing field");
    }
    return nodes.item(0).getTextContent().trim();
  }

  private static String envelope(String body) {
    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
                       xmlns:aq="urn:aquaco:billing:v1">
          <soap:Body>%s</soap:Body>
        </soap:Envelope>
        """.formatted(body);
  }

  private static String fault(String code) {
    return envelope("<soap:Fault><faultcode>soap:Client</faultcode>"
        + "<faultstring>Payment rejected</faultstring><detail><aq:PaymentError>"
        + "<aq:Code>" + code + "</aq:Code></aq:PaymentError></detail></soap:Fault>");
  }

  private static void send(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var output = exchange.getResponseBody()) {
      output.write(bytes);
    }
  }
}
