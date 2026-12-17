
package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Contract tests for AquaCo payment, inquiry and status query. */
class AquaCoAdapterTest {

  private static final Map<String, String> ACCOUNT =
      Map.of("accountNumber", "12345678");

  private static final BigDecimal AMOUNT = new BigDecimal("350.00");

  private HttpServer server;

  @BeforeEach
  void startFakeAquaCo() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.start();
  }

  @AfterEach
  void stopFakeAquaCo() {
    server.stop(0);
  }

  private AquaCoAdapter adapter(long timeoutMillis) {
    String url = "http://localhost:" + server.getAddress().getPort();
    return new AquaCoAdapter(url, Duration.ofMillis(timeoutMillis));
  }

  private static String envelope(String body) {
    return """
        <?xml version="1.0" encoding="UTF-8"?>
        <soap:Envelope
            xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
            xmlns:aq="urn:aquaco:billing:v1">
          <soap:Body>
            %s
          </soap:Body>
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

  private void stub(
      int status,
      String xml,
      long delayMillis,
      AtomicReference<String> requestBody,
      AtomicReference<String> contentType,
      AtomicInteger calls) {

    server.createContext("/soap", exchange -> {
      calls.incrementAndGet();

      String body = new String(
          exchange.getRequestBody().readAllBytes(),
          StandardCharsets.UTF_8);

      if (requestBody != null) {
        requestBody.set(body);
      }

      if (contentType != null) {
        contentType.set(
            exchange.getRequestHeaders().getFirst("Content-Type"));
      }

      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }

      byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);

      exchange.getResponseHeaders().set(
          "Content-Type", "text/xml; charset=utf-8");

      exchange.sendResponseHeaders(status, bytes.length);

      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    });
  }

  private void stub(int status, String xml) {
    stub(status, xml, 0, null, null, new AtomicInteger());
  }

  @Test
  void sendsSoapRequestAndConfirmsSuccessfulPayment() {
    AtomicReference<String> body = new AtomicReference<>();
    AtomicReference<String> contentType = new AtomicReference<>();

    String response = envelope("""
        <aq:PayWaterBillResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:ReceiptNumber>AQ-R-1001</aq:ReceiptNumber>
        </aq:PayWaterBillResponse>
        """);

    stub(200, response, 0, body, contentType, new AtomicInteger());

    BillerResponse answer =
        adapter(2000).pay("P-77", ACCOUNT, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("AQ-R-1001");

    assertThat(body.get())
        .contains("PayWaterBillRequest")
        .contains("P-77")
        .contains("12345678")
        .contains("350.00");

    assertThat(contentType.get()).startsWith("text/xml");
  }

  @Test
  void overpaymentRejectionReturnsClearRefusalReason() {
    stub(500, fault("OVERPAYMENT"));

    BillerResponse answer =
        adapter(2000).pay("P-77", ACCOUNT, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason())
        .isEqualTo("payment amount exceeds the outstanding water bill");
  }

  @Test
  void invalidAccountReturnsClearRefusalReason() {
    stub(500, fault("INVALID_ACCOUNT"));

    BillerResponse answer =
        adapter(2000).pay("P-77", ACCOUNT, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason())
        .isEqualTo("the water account number is not valid");
  }

  @Test
  void unknownProviderErrorIsNotTreatedAsDefinitiveRefusal() {
    stub(500, fault("UNKNOWN_ERROR"));

    assertThat(adapter(2000).pay("P-77", ACCOUNT, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void malformedXmlIsNotTreatedAsSuccessfulPayment() {
    stub(200, "<invalid-xml>");

    assertThat(adapter(2000).pay("P-77", ACCOUNT, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void slowResponseReturnsTimeout() {
    String response = envelope("""
        <aq:PayWaterBillResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:ReceiptNumber>AQ-R-1001</aq:ReceiptNumber>
        </aq:PayWaterBillResponse>
        """);

    stub(200, response, 1200, null, null, new AtomicInteger());

    assertThat(adapter(300).pay("P-77", ACCOUNT, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void missingAccountNumberIsRefusedWithoutCallingAquaCo() {
    AtomicInteger calls = new AtomicInteger();

    String response = envelope("<aq:PayWaterBillResponse/>");

    stub(200, response, 0, null, null, calls);

    BillerResponse answer =
        adapter(2000).pay("P-77", Map.of(), AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(calls.get()).isZero();
  }

  @Test
  void inquiryReturnsOutstandingBillAmount() {
    AtomicReference<String> body = new AtomicReference<>();

    String response = envelope("""
        <aq:WaterBillInquiryResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:OutstandingAmount>350.00</aq:OutstandingAmount>
        </aq:WaterBillInquiryResponse>
        """);

    stub(200, response, 0, body, null, new AtomicInteger());

    var result = adapter(2000).inquire(ACCOUNT);

    assertThat(result).isPresent();
    assertThat(result.orElseThrow().billAmount())
        .isEqualByComparingTo("350.00");

    assertThat(body.get())
        .contains("WaterBillInquiryRequest")
        .contains("12345678");
  }

  @Test
  void inquiryReturnsEmptyForInvalidAccount() {
    stub(500, fault("INVALID_ACCOUNT"));

    assertThat(adapter(2000).inquire(ACCOUNT)).isEmpty();
  }

  @Test
  void inquiryRejectsMissingAccountWithoutCallingProvider() {
    AtomicInteger calls = new AtomicInteger();

    stub(200, envelope("<aq:WaterBillInquiryResponse/>"),
        0, null, null, calls);

    assertThatThrownBy(() -> adapter(2000).inquire(Map.of()))
        .isInstanceOf(WalletException.class);

    assertThat(calls.get()).isZero();
  }

  @Test
  void inquiryHandlesUnknownProviderError() {
    stub(503, fault("UNKNOWN_ERROR"));

    assertThatThrownBy(() -> adapter(2000).inquire(ACCOUNT))
        .isInstanceOf(WalletException.class);
  }

  @Test
  void inquiryRejectsMalformedXml() {
    stub(200, "<broken-xml>");

    assertThatThrownBy(() -> adapter(2000).inquire(ACCOUNT))
        .isInstanceOf(WalletException.class);
  }

  @Test
  void inquiryHandlesSlowProviderResponse() {
    String response = envelope("""
        <aq:WaterBillInquiryResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:OutstandingAmount>350.00</aq:OutstandingAmount>
        </aq:WaterBillInquiryResponse>
        """);

    stub(200, response, 1200, null, null, new AtomicInteger());

    assertThatThrownBy(() -> adapter(300).inquire(ACCOUNT))
        .isInstanceOf(WalletException.class);
  }

  @Test
  void queryReturnsConfirmedPaymentAndOriginalReceipt() {
    AtomicReference<String> body = new AtomicReference<>();

    String response = envelope("""
        <aq:PaymentStatusResponse>
          <aq:Status>SUCCESS</aq:Status>
          <aq:ReceiptNumber>AQ-R-1001</aq:ReceiptNumber>
        </aq:PaymentStatusResponse>
        """);

    stub(200, response, 0, body, null, new AtomicInteger());

    BillerResponse answer = adapter(2000).query("P-77");

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("AQ-R-1001");

    assertThat(body.get())
        .contains("PaymentStatusRequest")
        .contains("P-77")
        .doesNotContain("PayWaterBillRequest");
  }

  @Test
  void queryReturnsOriginalRefusalReason() {
    stub(500, fault("OVERPAYMENT"));

    BillerResponse answer = adapter(2000).query("P-77");

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason())
        .isEqualTo("payment amount exceeds the outstanding water bill");
  }

  @Test
  void queryKeepsUnknownPaymentUnresolved() {
    stub(200, envelope("""
        <aq:PaymentStatusResponse>
          <aq:Status>UNKNOWN</aq:Status>
        </aq:PaymentStatusResponse>
        """));

    assertThat(adapter(2000).query("P-UNKNOWN").result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void queryRejectsMalformedXml() {
    stub(200, "<broken-xml>");

    assertThat(adapter(2000).query("P-77").result())
        .isEqualTo(BillerResult.TIMEOUT);
  }
}
