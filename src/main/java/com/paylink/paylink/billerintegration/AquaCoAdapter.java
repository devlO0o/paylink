
package com.paylink.paylink.billerintegration;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/**
 * Talks to AquaCo through its SOAP/XML payment, inquiry and query API.
 * Only documented AquaCo error codes are treated as definitive refusals.
 */
@Component
class AquaCoAdapter implements BillerAdapter {

  static final String KEY = "AQUACO";

  private static final Logger log = LoggerFactory.getLogger(AquaCoAdapter.class);

  private static final BillerResponse NOT_SURE =
      new BillerResponse(BillerResult.TIMEOUT, null, null);

  private static final String OVERPAYMENT_REASON =
      "payment amount exceeds the outstanding water bill";

  private static final String INVALID_ACCOUNT_REASON =
      "the water account number is not valid";

  private final HttpClient client;
  private final URI endpoint;
  private final Duration timeout;

  @Autowired
  AquaCoAdapter(BillerSettings settings) {
    this(settings.aquaco().baseUrl(), settings.timeout());
  }

  AquaCoAdapter(String baseUrl, Duration timeout) {
    this.timeout = timeout;
    String normalizedUrl = baseUrl.endsWith("/")
        ? baseUrl.substring(0, baseUrl.length() - 1)
        : baseUrl;
    this.endpoint = URI.create(normalizedUrl + "/soap");
    this.client = HttpClient.newBuilder()
        .connectTimeout(timeout)
        .build();
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public BillerResponse pay(
      String reference, Map<String, String> inputValues, BigDecimal amount) {

    String account = inputValues == null
        ? null : inputValues.get("accountNumber");

    if (account == null || account.isBlank()) {
      return new BillerResponse(
          BillerResult.REFUSED, null, INVALID_ACCOUNT_REASON);
    }

    String requestXml = paymentRequest(reference, account, amount);

    HttpRequest request = HttpRequest.newBuilder(endpoint)
        .timeout(timeout)
        .header("Content-Type", "text/xml; charset=utf-8")
        .header("Accept", "text/xml")
        .POST(HttpRequest.BodyPublishers.ofString(
            requestXml, StandardCharsets.UTF_8))
        .build();

    try {
      HttpResponse<byte[]> response = client.send(
          request, HttpResponse.BodyHandlers.ofByteArray());

      return paymentAnswer(response.statusCode(), response.body());

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("AquaCo payment {} was interrupted", reference);
      return NOT_SURE;

    } catch (IOException | RuntimeException e) {
      log.warn("AquaCo gave no clear answer for payment {}: {}",
          reference, e.toString());
      return NOT_SURE;
    }
  }

  @Override
  public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
    String account = inputValues == null
        ? null : inputValues.get("accountNumber");

    if (account == null || account.isBlank()) {
      throw new WalletException(
          ErrorCode.INVALID_SERVICE, "send the water account number");
    }

    try {
      String body = """
          <aq:WaterBillInquiryRequest>
            <aq:AccountNumber>%s</aq:AccountNumber>
          </aq:WaterBillInquiryRequest>
          """.formatted(escapeXml(account));

      HttpResponse<byte[]> response = sendSoap(body);
      Document document = parseXml(response.body());

      if ("INVALID_ACCOUNT".equals(elementText(document, "Code"))) {
        return Optional.empty();
      }

      if (response.statusCode() == 200
          && "SUCCESS".equals(elementText(document, "Status"))) {
        String value = elementText(document, "OutstandingAmount");
        if (value != null) {
          BigDecimal amount = new BigDecimal(value);
          if (amount.signum() > 0 && amount.scale() <= 2) {
            return Optional.of(new BillInquiry(amount));
          }
        }
      }

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();

    } catch (Exception e) {
      log.warn("AquaCo inquiry failed: {}", e.toString());
    }

    throw new WalletException(
        ErrorCode.BILLER_UNAVAILABLE, "AquaCo cannot answer now");
  }

  @Override
  public BillerResponse query(String reference) {
    if (reference == null || reference.isBlank()) {
      return NOT_SURE;
    }

    try {
      String body = """
          <aq:PaymentStatusRequest>
            <aq:PaymentReference>%s</aq:PaymentReference>
          </aq:PaymentStatusRequest>
          """.formatted(escapeXml(reference));

      HttpResponse<byte[]> response = sendSoap(body);
      return paymentAnswer(response.statusCode(), response.body());

    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return NOT_SURE;

    } catch (IOException | RuntimeException e) {
      log.warn("AquaCo query failed: {}", e.toString());
      return NOT_SURE;
    }
  }

  private HttpResponse<byte[]> sendSoap(String body)
      throws IOException, InterruptedException {

    String xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <soap:Envelope
            xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:aq="urn:aquaco:billing:v1">
          <soap:Body>
            %s
          </soap:Body>
        </soap:Envelope>
        """.formatted(body);

    HttpRequest request = HttpRequest.newBuilder(endpoint)
        .timeout(timeout)
        .header("Content-Type", "text/xml; charset=utf-8")
        .header("Accept", "text/xml")
        .POST(HttpRequest.BodyPublishers.ofString(
            xml, StandardCharsets.UTF_8))
        .build();

    return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
  }

  private static String paymentRequest(
      String reference, String account, BigDecimal amount) {

    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <soap:Envelope
            xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:aq="urn:aquaco:billing:v1">
          <soap:Body>
            <aq:PayWaterBillRequest>
              <aq:PaymentReference>%s</aq:PaymentReference>
              <aq:AccountNumber>%s</aq:AccountNumber>
              <aq:Amount>%s</aq:Amount>
            </aq:PayWaterBillRequest>
          </soap:Body>
        </soap:Envelope>
        """.formatted(
            escapeXml(reference),
            escapeXml(account),
            amount == null ? "" : amount.toPlainString());
  }

  private static String escapeXml(String value) {
    if (value == null) {
      return "";
    }
    return value.replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;");
  }

  private static BillerResponse paymentAnswer(
      int statusCode, byte[] responseBody) {

    try {
      Document document = parseXml(responseBody);

      String code = elementText(document, "Code");

      if ("OVERPAYMENT".equals(code)) {
        return new BillerResponse(
            BillerResult.REFUSED, null, OVERPAYMENT_REASON);
      }

      if ("INVALID_ACCOUNT".equals(code)) {
        return new BillerResponse(
            BillerResult.REFUSED, null, INVALID_ACCOUNT_REASON);
      }

      String status = elementText(document, "Status");
      String receipt = elementText(document, "ReceiptNumber");

      if (statusCode >= 200 && statusCode < 300
          && "SUCCESS".equals(status)
          && receipt != null && !receipt.isBlank()) {
        return new BillerResponse(BillerResult.CONFIRMED, receipt, null);
      }

      return NOT_SURE;

    } catch (Exception e) {
      log.warn("AquaCo returned an invalid or unreadable SOAP response: {}",
          e.toString());
      return NOT_SURE;
    }
  }

  private static Document parseXml(byte[] responseBody) throws Exception {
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

    return factory.newDocumentBuilder().parse(
        new ByteArrayInputStream(responseBody));
  }

  private static String elementText(Document document, String name) {
    NodeList nodes = document.getElementsByTagNameNS("*", name);

    if (nodes.getLength() == 0) {
      return null;
    }

    return nodes.item(0).getTextContent().trim();
  }
}
