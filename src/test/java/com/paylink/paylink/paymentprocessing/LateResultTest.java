package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

/** Hard case 6: the biller sends its result later. A 350.00 bill, 2.50 fee, 1000.00 in wallet. */
@SpringBootTest
@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, FakeTeammates.class})
class LateResultTest {

  private static final BillerResponse CONFIRMED =
      new BillerResponse(BillerResult.CONFIRMED, "TN-1", null);
  private static final BillerResponse REFUSED =
      new BillerResponse(BillerResult.REFUSED, null, "wrong number");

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

  private UUID customerId;
  private UUID walletId;
  private BigDecimal feesBefore;

  @BeforeEach
  void newCustomer() {
    fakes.reset();
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, customerId);
    walletId = fakes.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
    feesBefore = feeIncome();
  }

  // ---------- the result comes after pay() is finished ----------

  /** TIMEOUT leaves the payment UNKNOWN, ACCEPTED_PENDING leaves it SENT_TO_BILLER. */
  @ParameterizedTest
  @EnumSource(names = {"TIMEOUT", "ACCEPTED_PENDING"})
  void lateSuccessCompletesThePayment(BillerResult firstAnswer) {
    Payment payment = pay(firstAnswer);

    lateResult(payment, CONFIRMED);

    assertCharged();
    assertThat(history()).endsWith(payment.getStatus().name(), "COMPLETED");
    assertThat(events.stream(PaymentCompleted.class)).hasSize(1);
    assertThat(fakes.billerCalls).hasValue(1);
  }

  @ParameterizedTest
  @EnumSource(names = {"TIMEOUT", "ACCEPTED_PENDING"})
  void lateRefusalGivesTheMoneyBack(BillerResult firstAnswer) {
    Payment payment = pay(firstAnswer);

    lateResult(payment, REFUSED);

    assertMoneyIsBack();
    assertThat(history()).endsWith(payment.getStatus().name(), "FAILED", "REFUNDED");
    assertThat(events.stream(PaymentFailed.class)).singleElement()
        .satisfies(event -> assertThat(event.reason()).isEqualTo("wrong number"));
  }

  // ---------- results that must change nothing ----------

  @Test
  void sameSuccessTwiceIsChargedOnceAndLogged(CapturedOutput log) {
    Payment payment = pay(BillerResult.TIMEOUT);

    lateResult(payment, CONFIRMED);
    lateResult(payment, CONFIRMED);

    assertCharged();
    assertThat(history()).containsOnlyOnce("COMPLETED");
    assertThat(events.stream(PaymentCompleted.class)).hasSize(1);
    assertThat(log).contains("Ignored a result for payment " + payment.getReference());
    assertThat(audit(payment.getReference())).isEmpty();
  }

  @Test
  void sameRefusalTwiceGivesTheMoneyBackOnce(CapturedOutput log) {
    Payment payment = pay(BillerResult.TIMEOUT);

    lateResult(payment, REFUSED);
    lateResult(payment, REFUSED);

    assertMoneyIsBack();
    assertThat(history()).containsOnlyOnce("REFUNDED");
    assertThat(events.stream(PaymentFailed.class)).hasSize(1);
    assertThat(log).contains("Ignored a result for payment " + payment.getReference());
    assertThat(audit(payment.getReference())).isEmpty();
  }

  @Test
  void refusalAfterSuccessChangesNothingAndIsAudited() {
    Payment payment = pay(BillerResult.CONFIRMED);

    lateResult(payment, REFUSED);

    assertCharged();
    assertThat(history()).endsWith("COMPLETED");
    assertThat(events.stream(PaymentFailed.class)).isEmpty();
    assertThat(audit(payment.getReference())).singleElement().asString()
        .contains("REFUSED", "COMPLETED");
  }

  @Test
  void successAfterRefundChangesNothingAndIsAudited() {
    Payment payment = pay(BillerResult.REFUSED);

    lateResult(payment, CONFIRMED);

    assertMoneyIsBack();
    assertThat(history()).endsWith("REFUNDED");
    assertThat(events.stream(PaymentCompleted.class)).isEmpty();
    assertThat(audit(payment.getReference())).singleElement().asString()
        .contains("CONFIRMED", "TN-1", "REFUNDED");
  }

  @Test
  void resultForAnUnknownReferenceIsAudited(CapturedOutput log) {
    String reference = "P-" + UUID.randomUUID();

    publisher.publishEvent(new BillerResultReceived(reference, CONFIRMED));

    assertThat(log).contains(reference);
    assertThat(audit(reference)).singleElement().asString().contains("no such payment");
  }

  // ---------- refuse and refund are one step ----------

  @Test
  void ifTheRefundFailsThePaymentIsNotLeftFailed() {
    Payment payment = pay(BillerResult.TIMEOUT);
    // the database refuses a negative held balance, so giving the money back must fail
    jdbc.update("update wallet set held_balance = 0 where id = ?", walletId);

    assertThatThrownBy(() -> lateResult(payment, REFUSED)).isInstanceOf(RuntimeException.class);

    assertThat(history()).endsWith("SENT_TO_BILLER", "UNKNOWN");
    assertThat(events.stream(PaymentFailed.class)).isEmpty();

    // the biller sends the result again when the problem is over
    jdbc.update("update wallet set held_balance = 352.50 where id = ?", walletId);
    lateResult(payment, REFUSED);

    assertMoneyIsBack();
    assertThat(history()).endsWith("UNKNOWN", "FAILED", "REFUNDED");
  }

  // ---------- two things at the same moment ----------

  @RepeatedTest(10)
  void twoSuccessesAtTheSameMomentAreChargedOnce() throws Exception {
    Payment payment = pay(BillerResult.TIMEOUT);

    atTheSameMoment(payment, CONFIRMED, CONFIRMED);

    assertCharged();
    assertThat(history()).containsOnlyOnce("COMPLETED");
  }

  @RepeatedTest(10)
  void successAndRefusalAtTheSameMomentMoveTheMoneyOnce() throws Exception {
    Payment payment = pay(BillerResult.TIMEOUT);

    atTheSameMoment(payment, CONFIRMED, REFUSED);

    // either one may come first, but never both
    if (history().contains("COMPLETED")) {
      assertCharged();
      assertThat(history()).doesNotContain("FAILED", "REFUNDED");
    } else {
      assertMoneyIsBack();
      assertThat(history()).endsWith("FAILED", "REFUNDED");
    }
    assertThat(audit(payment.getReference())).hasSize(1);
  }

  /** The result is faster than the answer to our own call, so pay() must return the new state. */
  @ParameterizedTest
  @EnumSource(names = {"TIMEOUT", "ACCEPTED_PENDING"})
  void resultDuringPayIsReturnedByPay(BillerResult answer) {
    fakes.billerAnswer = () -> {
      String reference = jdbc.queryForObject("select reference from payment where wallet_id = ?",
          String.class, walletId);
      publisher.publishEvent(new BillerResultReceived(reference, CONFIRMED));
      return new BillerResponse(answer, null, null);
    };

    Payment payment = pay();

    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    assertCharged();
    assertThat(events.stream(PaymentUnknown.class)).isEmpty();
  }

  // ---------- helpers ----------

  private Payment pay(BillerResult answer) {
    fakes.billerAnswer = () -> new BillerResponse(answer, null, null);
    return pay();
  }

  private Payment pay() {
    PayBillRequest request = new PayBillRequest(null, UUID.randomUUID(),
        Map.of("phoneNumber", "01000000000"), new BigDecimal("350.00"), PIN);
    return service.pay(customerId, null, request, UUID.randomUUID().toString());
  }

  /** What Tarek's callback will do. */
  private void lateResult(Payment payment, BillerResponse response) {
    publisher.publishEvent(new BillerResultReceived(payment.getReference(), response));
  }

  private void atTheSameMoment(Payment payment, BillerResponse first, BillerResponse second)
      throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Future<?>> results = List.of(first, second).stream().<Future<?>>map(response ->
          pool.submit(() -> {
            start.await();
            lateResult(payment, response);
            return null;
          })).toList();
      start.countDown();
      for (Future<?> result : results) {
        result.get(30, TimeUnit.SECONDS); // also fails the test if a result ended in an error
      }
    }
  }

  private void assertCharged() {
    assertWallet("647.50", "0.00");
    assertThat(feeIncome().subtract(feesBefore)).isEqualByComparingTo("2.50");
  }

  private void assertMoneyIsBack() {
    assertWallet("1000.00", "0.00");
    assertThat(feeIncome()).isEqualByComparingTo(feesBefore);
  }

  private void assertWallet(String available, String held) {
    Wallet wallet = wallets.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo(available);
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo(held);
  }

  private BigDecimal feeIncome() {
    return wallets.getWallet(fakes.feeIncomeWallet()).getAvailableBalance();
  }

  private List<String> audit(String reference) {
    return jdbc.queryForList("select reason from audit_log where action = 'IGNORE_BILLER_RESULT'"
        + " and entity_type = 'PAYMENT' and entity_id = ?", String.class, reference);
  }

  private List<String> history() {
    return jdbc.queryForList("select to_status from payment_status_history h"
        + " join payment p on p.id = h.payment_id where p.wallet_id = ? order by changed_at",
        String.class, walletId);
  }
}
