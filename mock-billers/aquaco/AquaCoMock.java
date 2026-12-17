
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

  private static final String NS = "urn:aquaco:billing:v1";

  private static final BigDecimal BILL_AMOUNT =
      new BigDecimal("350.00");

  private static final Set<String> MODES =
      Set.of("ok", "refuse", "error", "slow");

  private static final Map<String, PaymentOutcome> PAYMENTS =
      new ConcurrentHashMap<>();

  private static volatile String mode = "ok";

  private record PaymentOutcome(
      String account, BigDecimal amount, String receipt, String error) {
  }

  public static void main(String[] args) throws IOException {
    int port = Integer.parseInt(
        System.getenv().getOrDefault("PORT", "9102"));

    HttpServer server = HttpServer.create(
        new InetSocketAddress(port), 0);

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
        changeMode(exchange);

      } else if (path.equals("/soap") && method.equals("POST")) {
        soap(exchange);

      } else {
        send(exchange, 404, fault("NOT_FOUND"));
      }

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void changeMode(HttpExchange exchange)
      throws IOException {

    String body = new String(
        exchange.getRequestBody().readAllBytes(),
        StandardCharsets.UTF_8);

    var matcher = java.util.regex.Pattern
        .compile("\"mode\"\\s*:\\s*\"([^\"]+)\"")
        .matcher(body);

    if (matcher.find() && MODES.contains(matcher.group(1))) {
      mode = matcher.group(1);
      send(exchange, 200, "<mode>" + mode + "</mode>");
    } else {
      send(exchange, 400, fault("BAD_MODE"));
    }
  }

  private static void soap(HttpExchange exchange)
      throws IOException, InterruptedException {

    String currentMode = mode;

    Thread.sleep(currentMode.equals("slow")
        ? 15000
        : ThreadLocalRandom.current().nextInt(2000, 4001));

    if (currentMode.equals("error")) {
      send(exchange, 503, fault("UNKNOWN_ERROR"));
      return;
    }

    Document document;
    try {
      document = parseXml(exchange.getRequestBody().readAllBytes());
    } catch (Exception e) {
      send(exchange, 400, fault("BAD_REQUEST"));
      return;
    }

    boolean payment = hasOperation(document, "PayWaterBillRequest");
    boolean inquiry = hasOperation(document, "WaterBillInquiryRequest");
    boolean query = hasOperation(document, "PaymentStatusRequest");

    int operations = (payment ? 1 : 0)
        + (inquiry ? 1 : 0)
        + (query ? 1 : 0);

    if (operations != 1) {
      send(exchange, 400, fault("BAD_REQUEST"));
      return;
    }

    try {
      if (payment) {
        pay(exchange, document, currentMode);
      } else if (inquiry) {
        inquire(exchange, document);
      } else {
        query(exchange, document);
      }
    } catch (IllegalArgumentException e) {
      send(exchange, 400, fault("BAD_REQUEST"));
    }
  }

  private static void pay(HttpExchange exchange, Document document,
      String currentMode) throws IOException {

    String account = field(document, "AccountNumber");
    String reference = field(document, "PaymentReference");
    BigDecimal amount = new BigDecimal(field(document, "Amount"));

    if (reference.isBlank() || amount.signum() <= 0
        || amount.scale() > 2) {
      throw new IllegalArgumentException("Invalid payment");
    }

    PaymentOutcome outcome = PAYMENTS.computeIfAbsent(reference, key -> {
      if (!validAccount(account)) {
        return new PaymentOutcome(
            account, amount, null, "INVALID_ACCOUNT");
      }

      if (currentMode.equals("refuse")
          || amount.compareTo(BILL_AMOUNT) > 0) {
        return new PaymentOutcome(
            account, amount, null, "OVERPAYMENT");
      }

      return new PaymentOutcome(
          account, amount, "AQ-" + UUID.randomUUID(), null);
    });

    if (!outcome.account().equals(account)
        || outcome.amount().compareTo(amount) != 0) {
      send(exchange, 409, fault("REFERENCE_CONFLICT"));
      return;
    }

    sendOutcome(exchange, outcome, "PayWaterBillResponse");
  }

  private static void inquire(HttpExchange exchange, Document document)
      throws IOException {

    String account = field(document, "AccountNumber");

    if (!validAccount(account)) {
      send(exchange, 500, fault("INVALID_ACCOUNT"));
      return;
    }

    send(exchange, 200, envelope("""
        <aq:WaterBillInquiryResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:OutstandingAmount>%s</aq:OutstandingAmount>
        </aq:WaterBillInquiryResponse>
        """.formatted(BILL_AMOUNT.toPlainString())));
  }

  private static void query(HttpExchange exchange, Document document)
      throws IOException {

    String reference = field(document, "PaymentReference");

    if (reference.isBlank()) {
      throw new IllegalArgumentException("Missing reference");
    }

    PaymentOutcome outcome = PAYMENTS.get(reference);

    if (outcome == null) {
      send(exchange, 200, envelope("""
          <aq:PaymentStatusResponse>
            <aq:Status>UNKNOWN</aq:Status>
          </aq:PaymentStatusResponse>
          """));
      return;
    }

    sendOutcome(exchange, outcome, "PaymentStatusResponse");
  }

  private static void sendOutcome(HttpExchange exchange,
      PaymentOutcome outcome, String responseName) throws IOException {

    if (outcome.error() != null) {
      send(exchange, 500, fault(outcome.error()));
      return;
    }

    send(exchange, 200, envelope("""
        <aq:%s>
          <aq:Status>SUCCESS</aq:Status>
          <aq:ReceiptNumber>%s</aq:ReceiptNumber>
        </aq:%s>
        """.formatted(
            responseName, outcome.receipt(), responseName)));
  }

  private static boolean validAccount(String account) {
    return account.matches("[0-9]{8}") && !account.startsWith("9");
  }

  private static boolean hasOperation(Document document, String name) {
    return document.getElementsByTagNameNS(NS, name).getLength() == 1;
  }

  private static String field(Document document, String name) {
    var nodes = document.getElementsByTagNameNS(NS, name);

    if (nodes.getLength() != 1) {
      throw new IllegalArgumentException("Missing field");
    }

    return nodes.item(0).getTextContent().trim();
  }

  private static Document parseXml(byte[] bytes) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();

    factory.setNamespaceAware(true);
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature(
        "http://apache.org/xml/features/disallow-doctype-decl", true);
    factory.setFeature(
        "http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature(
        "http://xml.org/sax/features/external-parameter-entities", false);
    factory.setXIncludeAware(false);
    factory.setExpandEntityReferences(false);
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

    return factory.newDocumentBuilder()
        .parse(new ByteArrayInputStream(bytes));
  }

  private static String envelope(String body) {
    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <soap:Envelope
            xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:aq="urn:aquaco:billing:v1">
          <soap:Body>%s</soap:Body>
        </soap:Envelope>
        """.formatted(body);
  }

  private static String fault(String code) {
    return envelope("""
        <soap:Fault>
          <faultcode>soap:Client</faultcode>
          <faultstring>Payment rejected</faultstring>
          <detail>
            <aq:PaymentError>
              <aq:Code>%s</aq:Code>
            </aq:PaymentError>
          </detail>
        </soap:Fault>
        """.formatted(code));
  }

  private static void send(HttpExchange exchange, int status,
      String body) throws IOException {

    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);

    exchange.getResponseHeaders().set(
        "Content-Type", "text/xml; charset=utf-8");

    exchange.sendResponseHeaders(status, bytes.length);

    try (var output = exchange.getResponseBody()) {
      output.write(bytes);
    }
  }
}
