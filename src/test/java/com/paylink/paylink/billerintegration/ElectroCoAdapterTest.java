package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.contract.BillInquiry;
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** ElectroCo's answers become the four answers of PayLink, and a doubt is never a refusal. */
class ElectroCoAdapterTest {

  private static final Map<String, String> METER = Map.of("meterNumber", "123456");
  private static final BigDecimal AMOUNT = new BigDecimal("350.00");

  private HttpServer server;

  @BeforeEach
  void startFakeElectroCo() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.start();
  }

  @AfterEach
  void stopFakeElectroCo() {
    server.stop(0);
  }

  private ElectroCoAdapter adapter(long timeoutMillis) {
    String url = "http://localhost:" + server.getAddress().getPort();
    return new ElectroCoAdapter(new BillerSettings(Duration.ofMillis(timeoutMillis),
        new BillerSettings.Endpoint(url)));
  }

  private void stub(String path, int status, String json, long delayMillis,
      AtomicReference<String> seenBody) {
    server.createContext(path, exchange -> {
      String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      if (seenBody != null) {
        seenBody.set(body);
      }
      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(bytes);
      }
    });
  }

  private void stub(String path, int status, String json) {
    stub(path, status, json, 0, null);
  }

  @Test
  void confirmedWhenElectroCoPays() {
    stub("/payments", 200, "{\"status\":\"PAID\",\"receipt\":\"EC-1\"}");

    BillerResponse answer = adapter(2000).pay("P-1", METER, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("EC-1");
  }

  @Test
  void sendsTheReferenceTheMeterAndTheAmount() {
    AtomicReference<String> body = new AtomicReference<>();
    stub("/payments", 200, "{\"status\":\"PAID\",\"receipt\":\"EC-1\"}", 0, body);

    adapter(2000).pay("P-77", METER, AMOUNT);

    assertThat(body.get()).contains("\"reference\":\"P-77\"", "\"meterNumber\":\"123456\"",
        "350.00");
  }

  @Test
  void refusedWithClearReasonWhenTheMeterIsUnknown() {
    stub("/payments", 422, "{\"error\":\"INVALID_METER\"}");

    BillerResponse answer = adapter(2000).pay("P-1", METER, AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason()).isEqualTo("the meter number is not known to ElectroCo");
  }

  @Test
  void unknownErrorCodeIsNotRefusal() {
    stub("/payments", 422, "{\"error\":\"SOMETHING_NEW\"}");

    assertThat(adapter(2000).pay("P-1", METER, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void serverErrorIsNotRefusal() {
    stub("/payments", 500, "{\"error\":\"SERVER_ERROR\"}");

    assertThat(adapter(2000).pay("P-1", METER, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void slowAnswerIsNotRefusal() {
    stub("/payments", 200, "{\"status\":\"PAID\",\"receipt\":\"EC-1\"}", 1500, null);

    assertThat(adapter(300).pay("P-1", METER, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void billerThatIsDownIsNotRefusal() {
    BillerAdapter adapter = adapter(2000);
    server.stop(0);

    assertThat(adapter.pay("P-1", METER, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void missingMeterNumberIsRefusedWithoutCallingElectroCo() {
    BillerResponse answer = adapter(2000).pay("P-1", Map.of(), AMOUNT);

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
  }

  @Test
  void queryFindsPaymentThatWasMade() {
    stub("/payments/P-1", 200, "{\"status\":\"PAID\",\"receipt\":\"EC-1\"}");

    BillerResponse answer = adapter(2000).query("P-1");

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("EC-1");
  }

  @Test
  void queryOfAnUnknownReferenceIsNotSure() {
    stub("/payments/P-9", 404, "{\"error\":\"UNKNOWN_PAYMENT\"}");

    assertThat(adapter(2000).query("P-9").result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void inquiryGivesTheBillWithoutTheFee() {
    stub("/bills/123456", 200, "{\"meterNumber\":\"123456\",\"amountDue\":350.00}");

    Optional<BillInquiry> bill = adapter(2000).inquire(METER);

    assertThat(bill).isPresent();
    assertThat(bill.get().billAmount()).isEqualByComparingTo("350.00");
  }

  @Test
  void inquiryOfAnUnknownMeterIsEmpty() {
    stub("/bills/123456", 404, "{\"error\":\"INVALID_METER\"}");

    assertThat(adapter(2000).inquire(METER)).isEmpty();
  }
}
