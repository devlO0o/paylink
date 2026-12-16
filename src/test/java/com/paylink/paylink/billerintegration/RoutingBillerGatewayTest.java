package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerLookup;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerRoute;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** The gateway finds the adapter of the biller, stops after the time limit and never guesses. */
class RoutingBillerGatewayTest {

  private static final UUID SERVICE = UUID.randomUUID();
  private static final BigDecimal AMOUNT = new BigDecimal("350.00");

  private final FakeAdapter fake = new FakeAdapter("FAKE");

  private RoutingBillerGateway gateway(BillerLookup lookup, long timeoutMillis,
      BillerAdapter... adapters) {
    BillerSettings settings = new BillerSettings(Duration.ofMillis(timeoutMillis),
        new BillerSettings.Endpoint("http://unused"));
    return new RoutingBillerGateway(lookup, new BillerAdapterFactory(List.of(adapters)),
        settings);
  }

  private RoutingBillerGateway gatewayWithRoute(String key, boolean active, long timeoutMillis) {
    return gatewayWithRoute(key, active, true, timeoutMillis);
  }

  private RoutingBillerGateway gatewayWithRoute(
      String key, boolean active, boolean supportsInquiry, long timeoutMillis) {
    return gateway(
        id -> Optional.of(new BillerRoute(key, active, supportsInquiry)), timeoutMillis, fake);
  }

  private BillerResponse pay(RoutingBillerGateway gateway) {
    return gateway.pay(SERVICE, "P-1", Map.of(), AMOUNT);
  }

  @Test
  void sendsThePaymentToTheAdapterOfTheBiller() {
    fake.answer = () -> new BillerResponse(BillerResult.CONFIRMED, "F-1", null);

    BillerResponse answer = pay(gatewayWithRoute("FAKE", true, 1000));

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(answer.billerReference()).isEqualTo("F-1");
  }

  @Test
  void disabledServiceIsRefusedAndTheBillerIsNotCalled() {
    BillerResponse answer = pay(gatewayWithRoute("FAKE", false, 1000));

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason()).isEqualTo("this service is not available now");
    assertThat(fake.calls.get()).isZero();
  }

  @Test
  void anUnknownServiceIsRefused() {
    BillerResponse answer = pay(gateway(id -> Optional.empty(), 1000, fake));

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(fake.calls.get()).isZero();
  }

  @Test
  void billerWithoutAdapterIsRefused() {
    BillerResponse answer = pay(gatewayWithRoute("NOBODY", true, 1000));

    assertThat(answer.result()).isEqualTo(BillerResult.REFUSED);
    assertThat(answer.reason()).isEqualTo("this biller is not connected");
  }

  @Test
  void slowBillerGivesTimeoutAtTheTimeLimit() {
    fake.answer = () -> {
      sleep(3000);
      return new BillerResponse(BillerResult.CONFIRMED, "F-1", null);
    };
    long start = System.nanoTime();

    BillerResponse answer = pay(gatewayWithRoute("FAKE", true, 300));

    long millis = Duration.ofNanos(System.nanoTime() - start).toMillis();
    assertThat(answer.result()).isEqualTo(BillerResult.TIMEOUT);
    assertThat(millis).isLessThan(2000);
  }

  @Test
  void anErrorInTheAdapterIsTimeoutAndNotRefused() {
    fake.answer = () -> {
      throw new IllegalStateException("boom");
    };

    assertThat(pay(gatewayWithRoute("FAKE", true, 1000)).result())
        .isEqualTo(BillerResult.TIMEOUT);
  }

  @Test
  void queryAsksEvenWhenTheServiceWasDisabledAfterTheHold() {
    fake.answer = () -> new BillerResponse(BillerResult.CONFIRMED, "F-1", null);

    BillerResponse answer = gatewayWithRoute("FAKE", false, 1000).query(SERVICE, "P-1");

    assertThat(answer.result()).isEqualTo(BillerResult.CONFIRMED);
  }

  @Test
  void inquiryIsRejectedWhenTheServiceDoesNotSupportIt() {
    RoutingBillerGateway gateway = gatewayWithRoute("FAKE", true, false, 1000);

    assertThatThrownBy(() -> gateway.inquire(SERVICE, Map.of()))
        .isInstanceOfSatisfying(WalletException.class, error ->
            assertThat(error.getCode()).isEqualTo(ErrorCode.INVALID_SERVICE));
    assertThat(fake.inquiryCalls.get()).isZero();
  }

  @Test
  void newBillerNeedsOnlyNewAdapter() {
    FakeAdapter newCo = new FakeAdapter("NEWCO");
    newCo.answer = () -> new BillerResponse(BillerResult.CONFIRMED, "N-1", null);
    RoutingBillerGateway gateway =
        gateway(id -> Optional.of(new BillerRoute("NEWCO", true)), 1000, fake, newCo);

    BillerResponse answer = pay(gateway);

    assertThat(answer.billerReference()).isEqualTo("N-1");
    assertThat(fake.calls.get()).isZero();
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** An adapter whose answer the test chooses. */
  private static final class FakeAdapter implements BillerAdapter {

    private final String key;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger inquiryCalls = new AtomicInteger();
    private Supplier<BillerResponse> answer =
        () -> new BillerResponse(BillerResult.CONFIRMED, "F-0", null);

    FakeAdapter(String key) {
      this.key = key;
    }

    @Override
    public String key() {
      return key;
    }

    @Override
    public BillerResponse pay(String reference, Map<String, String> inputValues,
        BigDecimal amount) {
      calls.incrementAndGet();
      return answer.get();
    }

    @Override
    public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
      inquiryCalls.incrementAndGet();
      return Optional.empty();
    }

    @Override
    public BillerResponse query(String reference) {
      return answer.get();
    }
  }
}
