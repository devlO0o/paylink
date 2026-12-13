package com.paylink.paylink.paymentprocessing;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.FraudChain;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentHistory;
import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The real fraud chain on real saved payments. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FraudAndHistoryTest {

  @Autowired
  private FraudChain fraudChain;

  @Autowired
  private PaymentHistory history;

  @Autowired
  private PaymentRepository payments;

  @Autowired
  private WalletService wallets;

  @Autowired
  private AuditRecordRepository auditRecords;

  private final Instant start = Instant.now().minusSeconds(30);
  private UUID customerId;
  private UUID walletId;

  @BeforeEach
  void newCustomer() {
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    walletId = wallets.customerWallet(customerId);
  }

  private void save(String bill, Consumer<Payment> steps) {
    Payment payment = new Payment(customerId, walletId, null, UUID.randomUUID(), Map.of(),
        new BigDecimal(bill));
    payment.addFee(new BigDecimal("2.50"), BigDecimal.ZERO);
    steps.accept(payment);
    payments.save(payment);
  }

  /** Like PaymentService: the payment is saved before it is checked. */
  private FraudResult pay(String bill) {
    save(bill, p -> {});
    BigDecimal amount = new BigDecimal(bill);
    return fraudChain.check(customerId, walletId, amount, amount.add(new BigDecimal("2.50")));
  }

  @Test
  void historyCountsBillsWithoutFeesAndWithoutReturnedMoney() {
    assertThat(history.billsSince(customerId, start)).isEqualByComparingTo("0");

    save("10.00", p -> {});
    save("20.00", p -> {
      p.holdFunds();
      p.sendToBiller();
      p.timeout();
    });
    save("40.00", p -> {
      p.holdFunds();
      p.sendToBiller();
      p.confirm("EL-1");
    });
    save("1000.00", p -> p.reject("no"));
    save("2000.00", p -> {
      p.holdFunds();
      p.sendToBiller();
      p.refuse("no");
    });
    save("3000.00", p -> {
      p.holdFunds();
      p.sendToBiller();
      p.refuse("no");
      p.refund();
    });

    assertThat(history.billsSince(customerId, start)).isEqualByComparingTo("70.00");
    assertThat(history.attemptsSince(customerId, start)).isEqualTo(6);
    assertThat(history.attemptsSince(customerId, Instant.now().plusSeconds(1))).isZero();
    assertThat(history.attemptsSince(UUID.randomUUID(), start)).isZero();
  }

  @Test
  void dailyLimitCountsThePaymentItselfOnce() {
    assertThat(pay("3000.00").passed()).isTrue();
    assertThat(pay("2000.00").passed()).isTrue(); // exactly 5000
    assertThat(pay("5.00").passed()).isFalse();
  }

  @Test
  void sixthAttemptBlocksTheWalletAndIsAudited() {
    for (int i = 0; i < 5; i++) {
      assertThat(pay("10.00").passed()).isTrue();
    }
    assertThat(wallets.isRestricted(walletId)).isFalse();

    assertThat(pay("10.00").reason()).contains("more than 5 payments");

    assertThat(wallets.isRestricted(walletId)).isTrue();
    assertThat(pay("10.00").reason()).isEqualTo("wallet is frozen or blocked");
    assertThat(auditRecords.findByEntityId(customerId.toString()))
        .filteredOn(r -> r.getAction().equals("REFUSE_PAYMENT"))
        .extracting(AuditRecord::getReason)
        .satisfiesExactlyInAnyOrder(
            reason -> assertThat(reason).startsWith("VelocityCheck"),
            reason -> assertThat(reason).startsWith("BlockedAccountCheck"));
  }
}
