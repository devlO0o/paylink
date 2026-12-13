package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Runs against a real Postgres (Testcontainers) with real transactions and row locks. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WalletServiceTest {

  private static final AtomicLong PHONES = new AtomicLong(1_100_000_000L);

  @Autowired
  private WalletService service;

  @Autowired
  private WalletRepository wallets;

  @Autowired
  private LedgerEntryRepository ledger;

  @Autowired
  private AuditRecordRepository auditRecords;

  @Autowired
  private JdbcTemplate jdbc;

  private UUID customerWallet(String topUp) {
    Customer customer = service.createCustomer("Test", "+20" + PHONES.incrementAndGet());
    UUID walletId = wallets.findByWalletTypeAndOwnerId(WalletType.CUSTOMER, customer.getId())
        .orElseThrow().getId();
    if (topUp != null) {
      service.topUp(walletId, new BigDecimal(topUp), TopUpSource.CARD);
    }
    return walletId;
  }

  private UUID agentWallet() {
    Agent agent = service.createAgent("Shop", "T-" + UUID.randomUUID());
    return wallets.findByWalletTypeAndOwnerId(WalletType.AGENT, agent.getId())
        .orElseThrow().getId();
  }

  private static BigDecimal money(String value) {
    return new BigDecimal(value);
  }

  private static void assertRefused(ThrowingCallable call, ErrorCode code) {
    assertThatThrownBy(call).isInstanceOf(WalletException.class)
        .extracting(e -> ((WalletException) e).getCode()).isEqualTo(code);
  }

  /** NFR-04: the stored balances always equal what the ledger says. */
  private void assertMatchesLedger(UUID walletId) {
    List<LedgerEntry> entries = ledger.findByWalletIdOrderByCreatedAtAsc(walletId);
    BigDecimal holds = sum(entries, Set.of(EntryType.HOLD));
    BigDecimal available = sum(entries, Set.of(EntryType.TOP_UP, EntryType.RELEASE,
        EntryType.FEE_INCOME, EntryType.COMMISSION, EntryType.REFUND)).subtract(holds);
    BigDecimal held = holds.subtract(sum(entries, Set.of(EntryType.RELEASE, EntryType.CAPTURE)));
    Wallet wallet = service.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo(available);
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo(held);
  }

  private static BigDecimal sum(List<LedgerEntry> entries, Set<EntryType> types) {
    return entries.stream().filter(e -> types.contains(e.getType()))
        .map(LedgerEntry::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  @Test
  void newCustomerIsBasicWithEmptyWalletAndAudited() {
    Customer customer = service.createCustomer("Mona", "+201000000001");
    Wallet wallet = wallets.findByWalletTypeAndOwnerId(WalletType.CUSTOMER, customer.getId())
        .orElseThrow();

    assertThat(customer.getLevel()).isEqualTo(VerificationLevel.BASIC);
    assertThat(wallet.getAvailableBalance()).isZero();
    assertThat(wallet.getHeldBalance()).isZero();
    assertThat(auditRecords.findByEntityId(customer.getId().toString()))
        .extracting(AuditRecord::getAction).containsExactly("CREATE_CUSTOMER");
  }

  @Test
  void duplicatePhoneIsRefused() {
    service.createCustomer("Ali", "+201000000002");

    assertRefused(() -> service.createCustomer("Ali", "+201000000002"),
        ErrorCode.PHONE_ALREADY_REGISTERED);
  }

  @Test
  void feeIncomeSystemWalletExists() {
    assertThat(wallets.findBySystemCode("FEE_INCOME")).get()
        .extracting(Wallet::getWalletType).isEqualTo(WalletType.SYSTEM);
  }

  @Test
  void topUpCreditsAvailableWithLedgerAndAudit() {
    UUID walletId = customerWallet(null);

    service.topUp(walletId, money("500.00"), TopUpSource.BANK_TRANSFER);

    assertThat(service.getWallet(walletId).getAvailableBalance()).isEqualByComparingTo("500.00");
    assertThat(ledger.findByWalletIdOrderByCreatedAtAsc(walletId))
        .extracting(LedgerEntry::getType).containsExactly(EntryType.TOP_UP);
    assertThat(auditRecords.findByEntityId(walletId.toString()))
        .extracting(AuditRecord::getAction).containsExactly("TOP_UP");
  }

  @Test
  void topUpOnlyForCustomerWallets() {
    assertRefused(() -> service.topUp(agentWallet(), money("10"), TopUpSource.CARD),
        ErrorCode.TOP_UP_NOT_ALLOWED);
  }

  @Test
  void invalidAmountsAreRefused() {
    UUID walletId = customerWallet(null);

    for (String bad : List.of("0", "-5", "1.005")) {
      assertRefused(() -> service.topUp(walletId, money(bad), TopUpSource.CARD),
          ErrorCode.INVALID_AMOUNT);
    }
    assertThat(ledger.findByWalletIdOrderByCreatedAtAsc(walletId)).isEmpty();
  }

  @Test
  void holdMovesAvailableToHeld() {
    // AC-03-B: 500.00 with a 125.00 hold -> 375.00 available, 125.00 held
    UUID walletId = customerWallet("500.00");

    service.hold(walletId, money("125.00"), UUID.randomUUID());

    Wallet wallet = service.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("375.00");
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo("125.00");
    assertMatchesLedger(walletId);
  }

  @Test
  void holdWithoutEnoughMoneyIsRefusedAndChangesNothing() {
    UUID walletId = customerWallet("50.00");

    assertRefused(() -> service.hold(walletId, money("50.01"), UUID.randomUUID()),
        ErrorCode.INSUFFICIENT_FUNDS);
    assertThat(service.getWallet(walletId).getAvailableBalance()).isEqualByComparingTo("50.00");
  }

  @Test
  void secondHoldForSamePaymentIsAnError() {
    UUID walletId = customerWallet("500.00");
    UUID payment = UUID.randomUUID();
    service.hold(walletId, money("10.00"), payment);

    assertRefused(() -> service.hold(walletId, money("10.00"), payment),
        ErrorCode.DUPLICATE_HOLD);
    assertThat(service.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("10.00");
  }

  @Test
  void restrictedWalletCannotHoldUntilLifted() {
    UUID walletId = customerWallet("500.00");
    WalletRestriction freeze =
        service.restrict(walletId, RestrictionReason.ADMIN_FREEZE, "suspicious", "CASE-1",
            null);

    assertRefused(() -> service.hold(walletId, money("10"), UUID.randomUUID()),
        ErrorCode.WALLET_RESTRICTED);

    service.liftRestriction(freeze.getId());
    service.hold(walletId, money("10"), UUID.randomUUID());
    assertThat(service.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("10");
  }

  @Test
  void expiredRestrictionNoLongerBlocks() {
    UUID walletId = customerWallet("500.00");
    service.restrict(walletId, RestrictionReason.VELOCITY, null, null,
        Instant.now().minusSeconds(1));

    assertThat(service.isRestricted(walletId)).isFalse();
    service.hold(walletId, money("10"), UUID.randomUUID());
  }

  @Test
  void captureTakesTheHoldAndRepeatDoesNothing() {
    UUID walletId = customerWallet("500.00");
    UUID payment = UUID.randomUUID();
    service.hold(walletId, money("352.50"), payment);

    service.captureHold(payment);
    service.captureHold(payment);

    Wallet wallet = service.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("147.50");
    assertThat(wallet.getHeldBalance()).isZero();
    assertThat(ledger.findByPaymentId(payment)).extracting(LedgerEntry::getType)
        .containsExactlyInAnyOrder(EntryType.HOLD, EntryType.CAPTURE);
    assertRefused(() -> service.releaseHold(payment), ErrorCode.HOLD_ALREADY_CAPTURED);
    assertMatchesLedger(walletId);
  }

  @Test
  void releaseGivesMoneyBackAndRepeatDoesNothing() {
    // Failed -> Refunded: the hold goes back to available (sequence-refund-failed-payment)
    UUID walletId = customerWallet("500.00");
    UUID payment = UUID.randomUUID();
    service.hold(walletId, money("352.50"), payment);

    service.releaseHold(payment);
    service.releaseHold(payment);

    Wallet wallet = service.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("500.00");
    assertThat(wallet.getHeldBalance()).isZero();
    assertRefused(() -> service.captureHold(payment), ErrorCode.HOLD_ALREADY_RELEASED);
    assertMatchesLedger(walletId);
  }

  @Test
  void closingAnUnknownPaymentIsAnError() {
    assertRefused(() -> service.captureHold(UUID.randomUUID()), ErrorCode.HOLD_NOT_FOUND);
  }

  @Test
  void creditTypeFollowsTheWalletType() {
    UUID feeWallet = wallets.findBySystemCode("FEE_INCOME").orElseThrow().getId();
    UUID agentWallet = agentWallet();

    service.credit(feeWallet, money("2.50"), "fee for payment P-1");
    service.credit(agentWallet, money("1.00"), "commission for payment P-1");

    assertThat(ledger.findByWalletIdOrderByCreatedAtAsc(agentWallet))
        .extracting(LedgerEntry::getType).containsExactly(EntryType.COMMISSION);
    assertThat(ledger.findByWalletIdOrderByCreatedAtAsc(feeWallet))
        .extracting(LedgerEntry::getType).contains(EntryType.FEE_INCOME);
    assertRefused(() -> service.credit(customerWallet(null), money("1"), "x"),
        ErrorCode.CREDIT_NOT_ALLOWED);
    assertMatchesLedger(agentWallet);
  }

  @Test
  void ledgerAndAuditCannotBeChanged() {
    UUID walletId = customerWallet("10.00");

    assertThatThrownBy(() -> jdbc.update("update ledger_entry set amount = 1 where wallet_id = ?",
        walletId)).hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.update("delete from audit_log where entity_id = ?",
        walletId.toString())).hasMessageContaining("append-only");
  }

  @Test
  void hardCase4TwoPaymentsAtOnceOnlyOneGetsTheMoney() throws Exception {
    // HC-04 / AC-09-B: 100.00 covers only one of two 80.00 payments arriving together
    UUID walletId = customerWallet("100.00");
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    Callable<ErrorCode> pay = () -> {
      start.await();
      try {
        service.hold(walletId, money("80.00"), UUID.randomUUID());
        return null;
      } catch (WalletException refused) {
        return refused.getCode();
      }
    };
    List<Future<ErrorCode>> results = new ArrayList<>(List.of(pool.submit(pay), pool.submit(pay)));
    start.countDown();
    List<ErrorCode> outcomes = new ArrayList<>();
    for (Future<ErrorCode> result : results) {
      outcomes.add(result.get());
    }
    pool.shutdown();

    assertThat(outcomes).containsExactlyInAnyOrder(null, ErrorCode.INSUFFICIENT_FUNDS);
    Wallet wallet = service.getWallet(walletId);
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("20.00");
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo("80.00");
    assertThat(ledger.findByWalletIdOrderByCreatedAtAsc(walletId))
        .filteredOn(e -> e.getType() == EntryType.HOLD).hasSize(1);
    assertMatchesLedger(walletId);
  }
}
