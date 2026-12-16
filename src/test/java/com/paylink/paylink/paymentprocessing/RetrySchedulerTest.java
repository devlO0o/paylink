package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.Wallet;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** Asking the biller again. The tests set the time and run the jobs, so nothing really waits. */
@SpringBootTest
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, FakeTeammates.class})
class RetrySchedulerTest {

  @Autowired
  private RetryScheduler scheduler;

  @Autowired
  private PaymentService service;

  @Autowired
  private ApplicationEventPublisher publisher;

  @Autowired
  private FakeTeammates fakes;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private ApplicationEvents events;

  @MockitoBean
  private Clock clock;

  private final Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
  private UUID customerId;
  private UUID walletId;

  @BeforeEach
  void newCustomer() {
    fakes.reset();
    when(clock.instant()).thenReturn(start);
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, customerId);
    walletId = fakes.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
  }

  // ---------- UNKNOWN: ask after 1, 5 and 15 minutes ----------

  /** Hard case 2: the biller is too slow, and later says that it did take the payment. */
  @Test
  void slowBillerIsUnknownThenCompletedWithoutPayingAgain() {
    Payment payment = pay(BillerResult.TIMEOUT);
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.UNKNOWN);
    assertWallet("647.50", "352.50");

    fakes.queryAnswer = () -> new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    askAgainAt(Duration.ofMinutes(1));
    askAgainAt(Duration.ofMinutes(5));

    assertThat(status(payment)).isEqualTo("COMPLETED");
    assertWallet("647.50", "0.00");
    assertThat(timesAsked(payment)).isEqualTo(1);
    assertThat(fakes.billerCalls).hasValue(1);
    assertThat(events.stream(PaymentCompleted.class)).hasSize(1);
  }

  @Test
  void refusalGivesTheMoneyBack() {
    Payment payment = pay(BillerResult.TIMEOUT);

    fakes.queryAnswer = () -> new BillerResponse(BillerResult.REFUSED, null, "wrong meter");
    askAgainAt(Duration.ofMinutes(1));

    assertThat(status(payment)).isEqualTo("REFUNDED");
    assertWallet("1000.00", "0.00");
    assertThat(events.stream(PaymentFailed.class)).hasSize(1);
  }

  /** AC-26-B: three questions at these times, then the payment waits for the reconciliation. */
  @ParameterizedTest
  @EnumSource(names = {"TIMEOUT", "ACCEPTED_PENDING"})
  void noClearAnswerIsAskedOnlyThreeTimes(BillerResult answer) {
    Payment payment = pay(BillerResult.TIMEOUT);
    fakes.queryAnswer = () -> new BillerResponse(answer, null, null);

    assertTimesAsked(payment, Duration.ofSeconds(59), 0);
    assertTimesAsked(payment, Duration.ofMinutes(1), 1);
    assertTimesAsked(payment, Duration.ofSeconds(299), 1);
    assertTimesAsked(payment, Duration.ofMinutes(5), 2);
    assertTimesAsked(payment, Duration.ofSeconds(899), 2);
    assertTimesAsked(payment, Duration.ofMinutes(15), 3);
    assertTimesAsked(payment, Duration.ofDays(1), 3);

    assertThat(status(payment)).isEqualTo("UNKNOWN");
    assertWallet("647.50", "352.50");
    assertThat(fakes.billerCalls).hasValue(1);
    assertThat(events.stream(PaymentUnknown.class)).hasSize(1);
  }

  @Test
  void errorWhileAskingCountsAsOneTry() {
    Payment payment = pay(BillerResult.TIMEOUT);
    fakes.queryAnswer = () -> {
      throw new IllegalStateException("connection lost");
    };

    assertTimesAsked(payment, Duration.ofMinutes(1), 1);
    assertTimesAsked(payment, Duration.ofMinutes(5), 2);

    assertThat(status(payment)).isEqualTo("UNKNOWN");
    assertWallet("647.50", "352.50");
  }

  @Test
  void finishedPaymentIsNotAsked() {
    Payment payment = pay(BillerResult.TIMEOUT);
    publisher.publishEvent(new BillerResultReceived(payment.getReference(),
        new BillerResponse(BillerResult.CONFIRMED, "TN-1", null)));

    assertTimesAsked(payment, Duration.ofMinutes(1), 0);
  }

  @Test
  void onePaymentWithAnErrorDoesNotStopTheOthers() {
    final Payment broken = pay(BillerResult.TIMEOUT);
    // the database refuses a negative held balance, so this payment cannot be completed
    jdbc.update("update wallet set held_balance = 0 where id = ?", walletId);
    newCustomer();
    final Payment good = pay(BillerResult.TIMEOUT);

    fakes.queryAnswer = () -> new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    askAgainAt(Duration.ofMinutes(1));

    assertThat(status(broken)).isEqualTo("UNKNOWN");
    assertThat(status(good)).isEqualTo("COMPLETED");
  }

  // ---------- SENT_TO_BILLER: UNKNOWN after 10 seconds (AC-21-B) ----------

  @Test
  void acceptedWithoutResultIsUnknownAfterTenSeconds() {
    Payment payment = pay(BillerResult.ACCEPTED_PENDING);
    Instant sentAt = jdbc.queryForObject("select updated_at from payment where id = ?",
        Timestamp.class, payment.getId()).toInstant();

    markUnknownAt(sentAt.plusMillis(9_999));
    assertThat(status(payment)).isEqualTo("SENT_TO_BILLER");
    assertThat(events.stream(PaymentUnknown.class)).isEmpty();

    Instant unknownSince = sentAt.plusSeconds(10);
    markUnknownAt(unknownSince);
    markUnknownAt(unknownSince.plusSeconds(1));
    assertThat(status(payment)).isEqualTo("UNKNOWN");
    assertWallet("647.50", "352.50");
    assertThat(events.stream(PaymentUnknown.class)).hasSize(1);

    // and from now on it is asked like every unknown payment
    when(clock.instant()).thenReturn(unknownSince.plusSeconds(60));
    scheduler.askAgain();
    assertThat(timesAsked(payment)).isEqualTo(1);
  }

  /** Our call to the biller can still be running when the 10 seconds are over. */
  @ParameterizedTest
  @EnumSource(names = {"TIMEOUT", "CONFIRMED"})
  void markedUnknownWhilePayIsStillWaiting(BillerResult answer) {
    fakes.billerAnswer = () -> {
      markUnknownAt(Instant.now().plusSeconds(10));
      return new BillerResponse(answer, null, null);
    };

    Payment payment = pay();

    assertThat(payment.getStatus()).isEqualTo(
        answer == BillerResult.CONFIRMED ? PaymentStatus.COMPLETED : PaymentStatus.UNKNOWN);
    assertThat(events.stream(PaymentUnknown.class)).hasSize(1);
  }

  // ---------- helpers ----------

  private Payment pay(BillerResult answer) {
    fakes.billerAnswer = () -> new BillerResponse(answer, null, null);
    return pay();
  }

  private Payment pay() {
    PayBillRequest request = new PayBillRequest(null, UUID.randomUUID(),
        Map.of("meterNumber", "123456"), new BigDecimal("350.00"), PIN);
    return service.pay(customerId, null, request, UUID.randomUUID().toString());
  }

  private void markUnknownAt(Instant time) {
    when(clock.instant()).thenReturn(time);
    scheduler.markUnknown();
  }

  private void askAgainAt(Duration afterStart) {
    when(clock.instant()).thenReturn(start.plus(afterStart));
    scheduler.askAgain();
  }

  private void assertTimesAsked(Payment payment, Duration afterStart, int times) {
    askAgainAt(afterStart);
    askAgainAt(afterStart); // the job runs every second, so it must not ask twice
    assertThat(timesAsked(payment)).as("asked after " + afterStart).isEqualTo(times);
  }

  private int timesAsked(Payment payment) {
    return Collections.frequency(fakes.queries, payment.getReference());
  }

  private String status(Payment payment) {
    return jdbc.queryForObject("select status from payment where id = ?", String.class,
        payment.getId());
  }

  private void assertWallet(String available, String held) {
    Wallet wallet = wallets.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo(available);
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo(held);
  }
}
