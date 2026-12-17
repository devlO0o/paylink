
package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;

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

/**
 * Contract tests for PayLink's AquaCo SOAP mock.
 * The error codes below belong to our mock contract.
 */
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
        contentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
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
    String response = envelope("""
        <soap:Fault>
          <faultcode>soap:Client</faultcode>
          <faultstring>Payment rejected</faultstring>
          <detail>
            <aq:PaymentError>
              <aq:Code>OVERPAYMENT</aq:Code>
            </aq:PaymentError>
          </detail>
        </soap:Fault>
        """);

    stub(500, response);

    BillerResponse answer =
        adapter(2000).pay("P-77", ACCOUNT, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason())
        .isEqualTo("payment amount exceeds the outstanding water bill");
  }

  @Test
  void invalidAccountReturnsClearRefusalReason() {
    String response = envelope("""
        <soap:Fault>
          <faultcode>soap:Client</faultcode>
          <faultstring>Invalid account</faultstring>
          <detail>
            <aq:PaymentError>
              <aq:Code>INVALID_ACCOUNT</aq:Code>
            </aq:PaymentError>
          </detail>
        </soap:Fault>
        """);

    stub(500, response);

    BillerResponse answer =
        adapter(2000).pay("P-77", ACCOUNT, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason())
        .isEqualTo("the water account number is not valid");
  }

  @Test
  void unknownProviderErrorIsNotTreatedAsDefinitiveRefusal() {
    String response = envelope("""
        <soap:Fault>
          <faultcode>soap:Server</faultcode>
          <faultstring>Unknown error</faultstring>
          <detail>
            <aq:PaymentError>
              <aq:Code>UNKNOWN_ERROR</aq:Code>
            </aq:PaymentError>
          </detail>
        </soap:Fault>
        """);

    stub(500, response);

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
}
