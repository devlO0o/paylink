package com.paylink.paylink.reconciliation;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.paylink.paylink.RabbitTestConfiguration;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.messaging.OutboxRelay;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Checks settlement resolution of unknown payments using the actual wallet and payment core. */
@SpringBootTest(properties = {
    "spring.rabbitmq.listener.simple.auto-startup=true",
    "paylink.reconciliation.cron=-",
    "paylink.reconciliation.zone=Africa/Cairo",
    "paylink.payments.poll=1h"
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RabbitTestConfiguration.class})
class UnknownReconciliationTest {

  private static final UUID SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a2");

  @Autowired
  private MockMvc mvc;
  @Autowired
  private WalletService wallets;
  @Autowired
  private JdbcTemplate jdbc;
  @Autowired
  private DailyReconciliation daily;
  @Autowired
  private OutboxRelay relay;
  @MockitoBean
  private BillerGateway billers;

  @Test
  void matchingSuccessCapturesHoldOnlyOnce() throws Exception {
    final Pending payment = unknownPayment();
    final SettlementEntry entry = settlement(payment, SERVICE, "350.00",
        SettlementEntry.Status.COMPLETED);
    daily.run(payment.day(), List.of(entry));
    assertStatus(payment, "COMPLETED");
    assertWallet(payment, "647.50", "0.00");
    final List<UUID> before = ledger(payment);
    daily.run(payment.day(), List.of(entry));
    assertStatus(payment, "COMPLETED");
    assertWallet(payment, "647.50", "0.00");
    assertThat(ledger(payment)).containsExactlyElementsOf(before);
  }

  @Test
  void matchingFailureReleasesHoldOnlyOnce() throws Exception {
    final Pending payment = unknownPayment();
    final SettlementEntry entry = settlement(payment, SERVICE, "350.00",
        SettlementEntry.Status.FAILED);
    daily.run(payment.day(), List.of(entry));
    assertStatus(payment, "REFUNDED");
    assertWallet(payment, "1000.00", "0.00");
    final List<UUID> before = ledger(payment);
    daily.run(payment.day(), List.of(entry));
    assertStatus(payment, "REFUNDED");
    assertWallet(payment, "1000.00", "0.00");
    assertThat(ledger(payment)).containsExactlyElementsOf(before);
  }

  @Test
  void missingAndMismatchedSettlementKeepsMoneyHeld() throws Exception {
    final Pending payment = unknownPayment();
    final List<UUID> before = ledger(payment);
    ReconciliationReport missing = daily.run(payment.day(), List.of());
    assertDifference(missing, payment, ReconciliationDiscrepancy.Kind.UNRESOLVED_PAYMENT);
    ReconciliationReport wrongAmount = daily.run(payment.day(), List.of(
        settlement(payment, SERVICE, "351.00", SettlementEntry.Status.COMPLETED)));
    assertDifference(wrongAmount, payment, ReconciliationDiscrepancy.Kind.AMOUNT_MISMATCH);
    ReconciliationReport wrongService = daily.run(payment.day(), List.of(
        settlement(payment, UUID.randomUUID(), "350.00", SettlementEntry.Status.COMPLETED)));
    assertDifference(wrongService, payment, ReconciliationDiscrepancy.Kind.SERVICE_MISMATCH);
    assertStatus(payment, "UNKNOWN");
    assertWallet(payment, "647.50", "352.50");
    assertThat(ledger(payment)).containsExactlyElementsOf(before);
  }

  private Pending unknownPayment() throws Exception {
    String phone = UUID.randomUUID().toString().substring(0, 20);
    UUID customerId = wallets.createCustomer("Sara", phone).getId();
    setPin(jdbc, customerId);
    final UUID walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
    when(billers.pay(any(), any(), any(), any()))
        .thenReturn(new BillerResponse(BillerResult.TIMEOUT, null, null));
    mvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"serviceId":"%s","inputValues":{"accountNumber":"12345678"},
             "amount":350.00,"pin":"%s"}
            """.formatted(SERVICE, PIN)))
        .andExpect(jsonPath("$.status").value("UNKNOWN"));
    final String reference = jdbc.queryForObject(
        "select reference from payment where wallet_id = ?",
        String.class, walletId);
    relay.publishWaiting();
    await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
        "select count(*) from reconciliation_pending where reference = ?",
        Integer.class, reference) == 1);
    Timestamp unknownAt = jdbc.queryForObject(
        "select unknown_at from reconciliation_pending where reference = ?",
        Timestamp.class, reference);
    Pending payment = new Pending(walletId, reference,
        unknownAt.toInstant().atZone(ZoneId.of("Africa/Cairo")).toLocalDate());
    assertWallet(payment, "647.50", "352.50");
    return payment;
  }

  private static SettlementEntry settlement(Pending payment, UUID service, String amount,
      SettlementEntry.Status status) {
    return new SettlementEntry(payment.reference(), service, new BigDecimal(amount), status);
  }

  private static void assertDifference(ReconciliationReport report, Pending payment,
      ReconciliationDiscrepancy.Kind kind) {
    assertThat(report.discrepancies()).anySatisfy(difference -> {
      assertThat(difference.reference()).isEqualTo(payment.reference());
      assertThat(difference.kind()).isEqualTo(kind);
      assertThat(difference.priority()).isEqualTo(ReconciliationDiscrepancy.Priority.HIGH);
    });
  }

  private void assertStatus(Pending payment, String status) {
    assertThat(jdbc.queryForObject("select status from payment where reference = ?",
        String.class, payment.reference())).isEqualTo(status);
  }

  private void assertWallet(Pending payment, String available, String held) {
    assertThat(wallets.getWallet(payment.walletId()).getAvailableBalance())
        .isEqualByComparingTo(available);
    assertThat(wallets.getWallet(payment.walletId()).getHeldBalance()).isEqualByComparingTo(held);
  }

  private List<UUID> ledger(Pending payment) {
    return jdbc.queryForList("select id from ledger_entry where wallet_id = ? order by id",
        UUID.class, payment.walletId());
  }

  record Pending(UUID walletId, String reference, LocalDate day) {
  }
}
