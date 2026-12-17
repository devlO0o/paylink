package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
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

/** Tests the asynchronous TopUpNet adapter against a local HTTP stub. */
class TopUpNetAdapterTest {

  private static final Map<String, String> INPUT = Map.of("phoneNumber", "01012345678");
  private static final BigDecimal AMOUNT = new BigDecimal("50.00");
  private HttpServer server;
  private final AtomicInteger calls = new AtomicInteger();
  private final AtomicReference<String> requestBody = new AtomicReference<>();
  private final AtomicReference<String> requestMethod = new AtomicReference<>();

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.start();
  }

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  private TopUpNetAdapter adapter() {
    return new TopUpNetAdapter("http://localhost:" + server.getAddress().getPort(),
        Duration.ofSeconds(2));
  }

  private void stub(String path, int statusCode, String json) {
    server.createContext(path, exchange -> {
      try {
        calls.incrementAndGet();
        requestMethod.set(exchange.getRequestMethod());
        requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
            StandardCharsets.UTF_8));
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        exchange.getResponseBody().write(bytes);
      } finally {
        exchange.close();
      }
    });
  }

  @Test
  void acceptedPaymentRemainsPending() {
    stub("/payments", 202, """
        {"status":"accepted","billerReference":"TN-1001"}
        """);

    BillerResponse response = adapter().pay("P-77", INPUT, AMOUNT);

    assertThat(response.result()).isEqualTo(BillerResult.ACCEPTED_PENDING);
    assertThat(requestMethod.get()).isEqualTo("POST");
    assertThat(requestBody.get()).contains("P-77", "01012345678", "50.00");
    assertThat(calls.get()).isEqualTo(1);
  }

  @Test
  void queryReturnsConfirmedForFinalSuccess() {
    stub("/payments/P-77", 200, """
        {"status":"success","billerReference":"TN-1001"}
        """);

    BillerResponse response = adapter().query("P-77");

    assertThat(response.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(response.billerReference()).isEqualTo("TN-1001");
    assertThat(requestMethod.get()).isEqualTo("GET");
  }

  @Test
  void queryReturnsRefusedForFinalFailure() {
    stub("/payments/P-77", 200, """
        {"status":"failed","reason":"mobile top-up was rejected"}
        """);

    BillerResponse response = adapter().query("P-77");

    assertThat(response.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(response.reason()).isEqualTo("mobile top-up was rejected");
  }

  @Test
  void queryWithoutFinalResultReturnsTimeout() {
    stub("/payments/P-77", 200, """
        {"status":"accepted","billerReference":"TN-1001"}
        """);

    assertThat(adapter().query("P-77").result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void serverErrorDoesNotCauseRefund() {
    stub("/payments", 500, """
        {"error":"SERVER_ERROR"}
        """);

    assertThat(adapter().pay("P-77", INPUT, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void malformedResponseReturnsTimeout() {
    stub("/payments", 202, "not json");

    assertThat(adapter().pay("P-77", INPUT, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void missingPhoneIsRefusedWithoutProviderCall() {
    stub("/payments", 202, "{}");

    assertThat(adapter().pay("P-77", Map.of(), AMOUNT).result())
        .isEqualTo(BillerResult.REFUSED);
    assertThat(calls.get()).isZero();
  }

  @Test
  void topUpDoesNotSupportInquiry() {
    assertThat(adapter().inquire(INPUT)).isEmpty();
    assertThat(calls.get()).isZero();
  }
}
