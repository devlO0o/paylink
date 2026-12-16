package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.agent;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static com.paylink.paylink.LoginAndPin.support;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.Wallet;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import com.zaxxer.hikari.HikariDataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Phaser;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

/** The whole pay flow through the endpoint: a 350.00 bill with a 2.50 fee, 1000.00 in wallet. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, FakeTeammates.class})
class PayFlowTest {

  private static final UUID SERVICE = UUID.randomUUID();

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private FakeTeammates fakes;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private ApplicationEvents events;

  private UUID customerId;
  private UUID walletId;
  private String key;

  @BeforeEach
  void newCustomer() {
    fakes.reset();
    key = UUID.randomUUID().toString();
    customerId = wallets.createCustomer("Sara", key.substring(0, 20)).getId();
    setPin(jdbc, customerId);
    walletId = fakes.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
  }

  // ---------- the 4 answers of the biller ----------

  @Test
  void confirmedIsCompleted() throws Exception {
    BigDecimal feesBefore = feeIncome();

    pay("350.00")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.reason").value("payment completed"));

    assertWallet("647.50", "0.00");
    assertThat(feeIncome().subtract(feesBefore)).isEqualByComparingTo("2.50");
    assertThat(history())
        .containsExactly("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "COMPLETED");
    assertThat(events.stream(PaymentCompleted.class)).singleElement().satisfies(event -> {
      assertThat(event.customerId()).isEqualTo(customerId);
      assertThat(event.serviceId()).isEqualTo(SERVICE);
      assertThat(event.billAmount()).isEqualByComparingTo("350.00");
      assertThat(event.totalAmount()).isEqualByComparingTo("352.50");
    });
    assertThat(events.stream(PaymentFailed.class)).isEmpty();
  }

  @Test
  void refusedIsRefunded() throws Exception {
    fakes.billerAnswer = () -> new BillerResponse(BillerResult.REFUSED, null, "wrong meter");

    pay("350.00")
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REFUNDED"))
        .andExpect(jsonPath("$.reason").value("wrong meter"));

    assertWallet("1000.00", "0.00");
    assertThat(history())
        .containsExactly("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "FAILED", "REFUNDED");
    assertThat(events.stream(PaymentFailed.class)).singleElement().satisfies(event -> {
      assertThat(event.serviceId()).isEqualTo(SERVICE);
      assertThat(event.billAmount()).isEqualByComparingTo("350.00");
      assertThat(event.reason()).isEqualTo("wrong meter");
    });
    assertThat(events.stream(PaymentCompleted.class)).isEmpty();
  }

  @Test
  void timeoutIsUnknownAndTheMoneyStaysHeld() throws Exception {
    fakes.billerAnswer = () -> new BillerResponse(BillerResult.TIMEOUT, null, null);

    pay("350.00")
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("UNKNOWN"))
        .andExpect(jsonPath("$.reason").value("payment is being processed"));

    assertWallet("647.50", "352.50");
    assertThat(history())
        .containsExactly("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "UNKNOWN");
    assertOnlyUnknownPublished();
  }

  @Test
  void acceptedPendingStaysSentToBiller() throws Exception {
    fakes.billerAnswer = () -> new BillerResponse(BillerResult.ACCEPTED_PENDING, null, null);

    pay("350.00")
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("SENT_TO_BILLER"))
        .andExpect(jsonPath("$.reason").value("payment is being processed"));

    assertWallet("647.50", "352.50");
    assertThat(history()).containsExactly("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER");
    assertNoEvents();
  }

  @Test
  void errorWhileCallingTheBillerIsUnknownAndTheMoneyStaysHeld() throws Exception {
    fakes.billerAnswer = () -> {
      throw new IllegalStateException("connection lost");
    };

    pay("350.00")
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("UNKNOWN"));

    assertWallet("647.50", "352.50");
    assertOnlyUnknownPublished();
  }

  // ---------- rejected before the biller ----------

  @Test
  void failedFraudCheckIsRejected() throws Exception {
    fakes.fraudResult = new FraudResult(false, "daily limit reached");

    pay("350.00")
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("daily limit reached"));

    assertRejected();
  }

  @Test
  void notEnoughMoneyIsRejected() throws Exception {
    pay("999.00")
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("insufficient funds"));

    assertRejected();
  }

  private void assertRejected() {
    assertWallet("1000.00", "0.00");
    assertThat(history()).containsExactly("INITIATED", "REJECTED");
    assertThat(fakes.billerCalls).hasValue(0);
    assertNoEvents();
  }

  // ---------- who pays ----------

  @Test
  void customerCannotPayFromAnotherWallet() throws Exception {
    UUID otherCustomer = wallets.createCustomer("Omar", "O" + key.substring(0, 18)).getId();

    pay(customer(otherCustomer), body(customerId, "350.00", PIN));

    assertWallet("1000.00", "0.00");
    assertThat(history()).isEmpty();
  }

  @Test
  void agentIdInTheBodyIsIgnored() throws Exception {
    UUID agentId = wallets.createAgent("Shop", key).getId();

    pay(customer(customerId), body(null, "350.00", PIN)
        .replace("{\"customerId\"", "{\"agentId\": \"" + agentId + "\", \"customerId\""))
        .andExpect(status().isOk());

    assertThat(wallets.getWallet(fakes.agentWallet(agentId)).getAvailableBalance())
        .isEqualByComparingTo("0");
  }

  @Test
  void supportCannotPay() throws Exception {
    assertBadRequest(pay(support(), body(customerId, "350.00", PIN)));
  }

  // ---------- the PIN ----------

  @Test
  void wrongPinIsRejectedBeforeTheFraudCheck() throws Exception {
    fakes.fraudResult = new FraudResult(false, "daily limit reached");

    pay(customer(customerId), body(null, "350.00", "0000"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("wrong PIN"));

    assertRejected();
  }

  @Test
  void agentPaymentNeedsThePinOfTheCustomer() throws Exception {
    UUID agentId = wallets.createAgent("Shop", key).getId();

    pay(agent(agentId), body(customerId, "350.00", "0000"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.reason").value("wrong PIN"));

    assertRejected();
    assertThat(wrongTries()).isEqualTo(1);
  }

  @Test
  void lockedPinIsRejected() throws Exception {
    jdbc.update("update customer set pin_failures = 3 where id = ?", customerId);

    pay("350.00")
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("PIN is locked; set a new one to unlock it"));

    assertRejected();
  }

  @Test
  void customerWithoutPinIsRejected() throws Exception {
    jdbc.update("update customer set pin_hash = null where id = ?", customerId);

    pay("350.00")
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("set a payment PIN first"));

    assertRejected();
  }

  @Test
  void sameRequestAgainIsNotAnotherWrongTry() throws Exception {
    for (int i = 0; i < 4; i++) {
      pay(customer(customerId), body(null, "350.00", "0000"))
          .andExpect(status().is(422))
          .andExpect(jsonPath("$.reason").value("wrong PIN"));
    }

    assertRejected();
    assertThat(wrongTries()).isEqualTo(1);
  }

  @Test
  void pinIsHiddenWhenTheRequestIsPrinted() {
    PayBillRequest request =
        new JsonMapper().readValue(body(null, "350.00", "0000"), PayBillRequest.class);

    assertThat(request.toString()).contains("pin=***").doesNotContain("pin=0000");
  }

  private int wrongTries() {
    return jdbc.queryForObject("select pin_failures from customer where id = ?", Integer.class,
        customerId);
  }

  // ---------- idempotency key ----------

  @Test
  void samePaymentTwiceIsChargedOnce() throws Exception {
    String first = pay("350.00").andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    String second = pay("350.00").andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertThat(second).isEqualTo(first);
    assertWallet("647.50", "0.00");
    assertThat(fakes.billerCalls).hasValue(1);
    assertThat(events.stream(PaymentCompleted.class)).hasSize(1);
  }

  @Test
  void twoRequestsAtTheSameMomentAreChargedOnce() throws Exception {
    Phaser bothCheckedTheKey = new Phaser(2);
    fakes.fee = () -> {
      bothCheckedTheKey.arriveAndAwaitAdvance();
      return new BigDecimal("2.50");
    };
    Callable<Integer> request = () -> pay("350.00").andReturn().getResponse().getStatus();
    ExecutorService pool = Executors.newFixedThreadPool(2);
    List<Future<Integer>> results = List.of(pool.submit(request), pool.submit(request));
    for (Future<Integer> result : results) {
      // the second one gets 202 if the first one is still running
      assertThat(result.get(30, TimeUnit.SECONDS)).isIn(200, 202);
    }
    pool.shutdown();

    assertWallet("647.50", "0.00");
    assertThat(fakes.billerCalls).hasValue(1);
    assertThat(history())
        .containsExactly("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "COMPLETED");
  }

  @Test
  void sameKeyForAnotherPaymentIsConflict() throws Exception {
    pay("350.00");

    pay("400.00")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"))
        .andExpect(jsonPath("$.detail").isNotEmpty());

    assertWallet("647.50", "0.00");
  }

  // ---------- fee and commission ----------

  @Test
  void agentGetsTheCommissionOutOfTheFee() throws Exception {
    BigDecimal feesBefore = feeIncome();
    UUID agentId = wallets.createAgent("Shop", key).getId();

    pay(agent(agentId), body(customerId, "350.00", PIN)).andExpect(status().isOk());

    assertThat(feeIncome().subtract(feesBefore)).isEqualByComparingTo("1.50");
    assertThat(wallets.getWallet(fakes.agentWallet(agentId)).getAvailableBalance())
        .isEqualByComparingTo("1.00");
  }

  @Test
  void zeroFeeCompletesWithoutCredits() throws Exception {
    fakes.fee = () -> BigDecimal.ZERO;
    BigDecimal feesBefore = feeIncome();
    UUID agentId = wallets.createAgent("Shop", key).getId();

    pay(agent(agentId), body(customerId, "350.00", PIN))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    assertWallet("650.00", "0.00");
    assertThat(feeIncome()).isEqualByComparingTo(feesBefore);
  }

  // ---------- around the biller call ----------

  @Test
  void paymentIsSavedAndNoConnectionIsHeldWhileWaitingForTheBiller() throws Exception {
    fakes.billerAnswer = () -> {
      assertThat(dataSource).isInstanceOfSatisfying(HikariDataSource.class, pool ->
          assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero());
      assertThat(jdbc.queryForObject("select status from payment where wallet_id = ?",
          String.class, walletId)).isEqualTo("SENT_TO_BILLER");
      return new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    };

    pay("350.00").andExpect(status().isOk());
  }

  @Test
  void paymentCompletesEvenWhenTheSmsFails() throws Exception {
    fakes.smsIsDown = true;

    pay("350.00")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));

    assertWallet("647.50", "0.00");
  }

  // ---------- bad requests ----------

  @ParameterizedTest
  @ValueSource(strings = {"0", "-5", "350.001", "null", "\"abc\""})
  void badAmountIsBadRequest(String amount) throws Exception {
    assertBadRequest(pay(amount));
  }

  @Test
  void missingKeyIsBadRequest() throws Exception {
    assertBadRequest(mockMvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(null, "350.00", PIN))));
  }

  @Test
  void missingPinIsBadRequest() throws Exception {
    assertBadRequest(pay(customer(customerId), body(null, "350.00", null)));

    assertThat(wrongTries()).isZero();
  }

  @Test
  void agentMustSayWhichCustomerPays() throws Exception {
    UUID agentId = wallets.createAgent("Shop", key).getId();

    assertBadRequest(pay(agent(agentId), body(null, "350.00", PIN)));
  }

  private void assertBadRequest(ResultActions answer) throws Exception {
    answer.andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.detail").isNotEmpty());
    assertWallet("1000.00", "0.00");
    assertThat(history()).isEmpty();
  }

  @Test
  void unknownCustomerIsNotFound() throws Exception {
    UUID agentId = wallets.createAgent("Shop", key).getId();

    pay(agent(agentId), body(UUID.randomUUID(), "350.00", PIN))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WALLET_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("wallet not found"));
  }

  // ---------- helpers ----------

  private ResultActions pay(String amount) throws Exception {
    return pay(customer(customerId), body(null, amount, PIN));
  }

  private ResultActions pay(RequestPostProcessor login, String body) throws Exception {
    return mockMvc.perform(post("/api/payments").with(login).with(csrf())
        .header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body));
  }

  /** Only an agent sends a customer id, the app sends null. */
  private static String body(UUID customer, String amount, String pin) {
    return """
        {"customerId": %s, "serviceId": "%s", "inputValues": {"meterNumber": "123"},
         "amount": %s, "pin": %s}
        """.formatted(quoted(customer), SERVICE, amount, quoted(pin));
  }

  private static String quoted(Object value) {
    return value == null ? null : "\"" + value + "\"";
  }

  private void assertWallet(String available, String held) {
    Wallet wallet = wallets.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo(available);
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo(held);
  }

  private void assertOnlyUnknownPublished() {
    UUID paymentId = jdbc.queryForObject("select id from payment where wallet_id = ?",
        UUID.class, walletId);
    assertThat(events.stream(PaymentUnknown.class)).containsExactly(
        new PaymentUnknown(paymentId, customerId, SERVICE, "P-" + paymentId,
            new BigDecimal("350.00"), new BigDecimal("352.50")));
    assertThat(events.stream(PaymentCompleted.class)).isEmpty();
    assertThat(events.stream(PaymentFailed.class)).isEmpty();
  }

  private void assertNoEvents() {
    assertThat(events.stream(PaymentCompleted.class)).isEmpty();
    assertThat(events.stream(PaymentFailed.class)).isEmpty();
    assertThat(events.stream(PaymentUnknown.class)).isEmpty();
  }

  private BigDecimal feeIncome() {
    return wallets.getWallet(fakes.feeIncomeWallet()).getAvailableBalance();
  }

  private List<String> history() {
    return jdbc.queryForList("select to_status from payment_status_history h"
        + " join payment p on p.id = h.payment_id where p.wallet_id = ? order by changed_at",
        String.class, walletId);
  }
}
