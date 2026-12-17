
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/** Verifies HC-07 without changing the final payment state or wallet ledger. */
@SpringBootTest(properties = {
    "spring.rabbitmq.listener.simple.auto-startup=true",
    "paylink.reconciliation.cron=-",
    "paylink.reconciliation.zone=Africa/Cairo"
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RabbitTestConfiguration.class})
class ReconciliationWalletTest {

  private static final UUID SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a2");

  @Autowired
  private MockMvc mvc;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DailyReconciliation reconciliation;

  @Autowired
  private OutboxRelay relay;

  @MockitoBean
  private BillerGateway billers;

  @Test
  void settlementConflictDoesNotChargeRefundedPaymentAgain() throws Exception {
    String phone = UUID.randomUUID().toString().substring(0, 20);
    UUID customerId = wallets.createCustomer("Sara", phone).getId();
    setPin(jdbc, customerId);

    UUID walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);

    when(billers.pay(any(), any(), any(), any()))
        .thenReturn(new BillerResponse(
            BillerResult.REFUSED, null, "payment rejected"));

    mvc.perform(post("/api/payments")
            .with(customer(customerId))
            .with(csrf())
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"serviceId":"%s","inputValues":{"accountNumber":"12345678"},
                 "amount":350.00,"pin":"%s"}
                """.formatted(SERVICE, PIN)))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REFUNDED"));

    String reference = jdbc.queryForObject(
        "select reference from payment where wallet_id = ?",
        String.class, walletId);

    assertWalletUnchanged(walletId);

    relay.publishWaiting();

    await().atMost(Duration.ofSeconds(20)).until(() ->
        jdbc.queryForObject(
            "select count(*) from reconciliation_payment where reference = ?",
            Integer.class, reference) == 1);

    Timestamp finishedAt = jdbc.queryForObject(
        "select finished_at from reconciliation_payment where reference = ?",
        Timestamp.class, reference);

    LocalDate day = finishedAt.toInstant()
        .atZone(ZoneId.of("Africa/Cairo")).toLocalDate();

    SettlementEntry settlement = new SettlementEntry(
        reference, SERVICE, new BigDecimal("350.00"),
        SettlementEntry.Status.COMPLETED);

    final List<UUID> ledgerBefore = ledgerEntries(walletId);

    ReconciliationReport report =
        reconciliation.run(day, List.of(settlement));

    assertThat(report.discrepancies())
        .filteredOn(difference -> reference.equals(difference.reference()))
        .singleElement()
        .satisfies(difference -> {
          assertThat(difference.kind())
              .isEqualTo(ReconciliationDiscrepancy.Kind.STATUS_MISMATCH);
          assertThat(difference.priority())
              .isEqualTo(ReconciliationDiscrepancy.Priority.HIGH);
        });

    assertThat(jdbc.queryForObject(
        "select status from payment where reference = ?",
        String.class, reference)).isEqualTo("REFUNDED");

    assertThat(jdbc.queryForObject(
        "select status from reconciliation_payment where reference = ?",
        String.class, reference)).isEqualTo("FAILED");

    assertThat(jdbc.queryForObject("""
        SELECT count(*) FROM reconciliation_discrepancy
        WHERE report_id = ? AND reference = ?
          AND priority = 'HIGH' AND review_status = 'OPEN'
        """, Integer.class, report.id(), reference)).isEqualTo(1);

    assertWalletUnchanged(walletId);
    assertThat(ledgerEntries(walletId))
        .containsExactlyElementsOf(ledgerBefore);
  }

  private void assertWalletUnchanged(UUID walletId) {
    assertThat(wallets.getWallet(walletId).getAvailableBalance())
        .isEqualByComparingTo("1000.00");
    assertThat(wallets.getWallet(walletId).getHeldBalance())
        .isEqualByComparingTo("0.00");
  }

  private List<UUID> ledgerEntries(UUID walletId) {
    return jdbc.queryForList(
        "select id from ledger_entry where wallet_id = ? order by id",
        UUID.class, walletId);
  }
}
