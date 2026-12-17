package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Checks the signed version two wire contract and unchanged internal payment semantics. */
class ElectroCoAdapterTest {

  private static final String SECRET = "electroco-test-only";
  private static final Map<String, String> METER = Map.of("meterNumber", "123456");
  private static final BigDecimal AMOUNT = new BigDecimal("350.00");
  private static final String PAID = "{\"status\":\"PAID\",\"receipt_id\":\"EC-1\"}";
  private final AtomicInteger signedCalls = new AtomicInteger();
  private final AtomicReference<String> seenBody = new AtomicReference<>();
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
    return adapter(timeoutMillis, SECRET);
  }

  private ElectroCoAdapter adapter(long timeoutMillis, String secret) {
    String url = "http://localhost:" + server.getAddress().getPort();
    return new ElectroCoAdapter(new BillerSettings(Duration.ofMillis(timeoutMillis),
        new BillerSettings.Endpoint(url)), secret);
  }

  private void stub(String path, int status, String json, long delayMillis) {
    server.createContext(path, exchange -> {
      try (exchange) {
        byte[] body = exchange.getRequestBody().readAllBytes();
        seenBody.set(new String(body, StandardCharsets.UTF_8));
        String prefix = exchange.getRequestMethod() + "\n" + exchange.getRequestURI() + "\n";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update(prefix.getBytes(StandardCharsets.UTF_8));
        String expected = HexFormat.of().formatHex(mac.doFinal(body));
        boolean valid = expected.equals(exchange.getRequestHeaders()
            .getFirst("X-ElectroCo-Signature"));
        if (valid) {
          signedCalls.incrementAndGet();
        }
        Thread.sleep(delayMillis);
        byte[] reply = (valid ? json : "{\"error\":\"INVALID_SIGNATURE\"}")
            .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(valid ? status : 401, reply.length);
        try (var out = exchange.getResponseBody()) {
          out.write(reply);
        }
      } catch (GeneralSecurityException e) {
        throw new IOException(e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
  }

  private void stub(String path, int status, String json) {
    stub(path, status, json, 0);
  }

  @Test
  void confirmedWhenElectroCoPays() {
    stub("/payments", 200, PAID);
    BillerResponse answer = adapter(2000).pay("P-1", METER, AMOUNT);
    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("EC-1");
    assertThat(signedCalls.get()).isEqualTo(1);
  }

  @Test
  void sendsTheReferenceTheMeterAndTheAmount() {
    stub("/payments", 200, PAID);
    adapter(2000).pay("P-77", METER, new BigDecimal("350.01"));
    assertThat(seenBody.get()).contains("\"payment_ref\":\"P-77\"",
        "\"meter_id\":\"123456\"", "\"amount_piasters\":35001")
        .doesNotContain("meterNumber", "350.01");
    assertThat(signedCalls.get()).isEqualTo(1);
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
    assertThat(adapter(2000).pay("P-1", METER, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void serverErrorIsNotRefusal() {
    stub("/payments", 500, "{\"error\":\"SERVER_ERROR\"}");
    assertThat(adapter(2000).pay("P-1", METER, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void slowAnswerIsNotRefusal() {
    stub("/payments", 200, PAID, 1500);
    assertThat(adapter(300).pay("P-1", METER, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void billerThatIsDownIsNotRefusal() {
    BillerAdapter adapter = adapter(2000);
    server.stop(0);
    assertThat(adapter.pay("P-1", METER, AMOUNT).result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void missingMeterNumberIsRefusedWithoutCallingElectroCo() {
    assertThat(adapter(2000).pay("P-1", Map.of(), AMOUNT).result())
        .isEqualTo(BillerResult.REFUSED);
    assertThat(signedCalls.get()).isZero();
  }

  @Test
  void queryFindsPaymentThatWasMade() {
    stub("/payments/P-1", 200, PAID);
    BillerResponse answer = adapter(2000).query("P-1");
    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("EC-1");
    assertThat(signedCalls.get()).isEqualTo(1);
  }

  @Test
  void queryOfAnUnknownReferenceIsNotSure() {
    stub("/payments/P-9", 404, "{\"error\":\"UNKNOWN_PAYMENT\"}");
    assertThat(adapter(2000).query("P-9").result()).isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void inquiryGivesTheBillWithoutTheFee() {
    stub("/bills/123456", 200, "{\"meter_id\":\"123456\",\"amount_due_piasters\":35001}");
    Optional<BillInquiry> bill = adapter(2000).inquire(METER);
    assertThat(bill).isPresent();
    assertThat(bill.get().billAmount()).isEqualByComparingTo("350.01");
    assertThat(signedCalls.get()).isEqualTo(1);
  }

  @Test
  void inquiryOfAnUnknownMeterIsEmpty() {
    stub("/bills/123456", 404, "{\"error\":\"INVALID_METER\"}");
    assertThat(adapter(2000).inquire(METER)).isEmpty();
  }

  @Test
  void wrongSignatureDoesNotBecomeRefusal() {
    stub("/payments", 200, PAID);
    assertThat(adapter(2000, "wrong").pay("P-1", METER, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
    assertThat(signedCalls.get()).isZero();
  }

  @Test
  void missingSecretPreventsUnsignedPayment() {
    stub("/payments", 200, PAID);
    assertThat(adapter(2000, "").pay("P-1", METER, AMOUNT).result())
        .isEqualTo(BillerResult.TIMEOUT);
    assertThat(seenBody.get()).isNull();
  }

  @Test
  void wrongSignatureMakesInquiryUnavailable() {
    stub("/bills/123456", 200, "{\"amount_due_piasters\":35000}");
    assertThatThrownBy(() -> adapter(2000, "wrong").inquire(METER))
        .isInstanceOf(WalletException.class);
    assertThat(signedCalls.get()).isZero();
  }
}
