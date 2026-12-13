package com.paylink.paylink.fraudchecks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.paylink.paylink.accountsandwallet.Customer;
import com.paylink.paylink.accountsandwallet.RestrictionReason;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentHistory;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The fraud rules of AC-16-B and AC-16-C, without a database. */
class FraudCheckServiceTest {

  private static final UUID CUSTOMER = UUID.randomUUID();
  private static final UUID WALLET = UUID.randomUUID();
  private static final Instant NOW = Instant.parse("2026-12-14T10:00:00Z");
  private static final Instant CAIRO_MIDNIGHT = Instant.parse("2026-12-13T22:00:00Z");

  private final WalletService wallets = mock();
  private final PaymentHistory history = mock();
  private final PaymentLimitsRepository limits = mock();
  private final AuditLog audit = mock();
  private final Customer customer = new Customer("Sara", "01000000000");

  @BeforeEach
  void normalCustomer() {
    when(wallets.getCustomer(CUSTOMER)).thenReturn(customer);
    when(limits.current()).thenReturn(new PaymentLimits(new LimitValues(money("5000.00"),
        money("30000.00"), money("5.00"), money("10000.00"))));
    when(history.billsSince(eq(CUSTOMER), any())).thenReturn(money("100.00"));
    when(history.attemptsSince(eq(CUSTOMER), any())).thenReturn(1);
  }

  private static BigDecimal money(String value) {
    return new BigDecimal(value);
  }

  private FraudResult checkAt(Instant now, String bill) {
    BigDecimal amount = money(bill);
    return new FraudCheckService(wallets, history, limits,
        new VelocityRule(5, Duration.ofSeconds(60), Duration.ofMinutes(10)), audit,
        Clock.fixed(now, ZoneOffset.UTC))
        .check(CUSTOMER, WALLET, amount, amount.add(money("2.50")));
  }

  private FraudResult check(String bill) {
    return checkAt(NOW, bill);
  }

  @Test
  void normalPaymentPassesAndIsNotAudited() {
    assertThat(check("100.00")).isEqualTo(new FraudResult(true, null));
    verifyNoInteractions(audit);
  }

  @Test
  void blockedWalletStopsTheChain() {
    when(wallets.isRestricted(WALLET)).thenReturn(true);

    assertThat(check("1.00")).isEqualTo(new FraudResult(false, "wallet is frozen or blocked"));
    verifyNoInteractions(history, limits);
  }

  @ParameterizedTest
  @CsvSource({"4.99, false", "5.00, true", "10000.00, true", "10000.01, false"})
  void singlePaymentMustBeInsideTheRange(String bill, boolean passed) {
    FraudResult result = check(bill);

    assertThat(result.passed()).isEqualTo(passed);
    if (!passed) {
      assertThat(result.reason()).contains("5.00", "10000.00");
    }
  }

  @ParameterizedTest
  @CsvSource({"BASIC, 5000.00, true", "BASIC, 5000.01, false", "VERIFIED, 5000.01, true",
      "VERIFIED, 30000.00, true", "VERIFIED, 30000.01, false"})
  void dailyLimitFollowsTheLevelAndCountsOnlyBills(String level, String today, boolean passed) {
    if (level.equals("VERIFIED")) {
      customer.upgradeToVerified();
    }
    when(history.billsSince(CUSTOMER, CAIRO_MIDNIGHT)).thenReturn(money(today));

    FraudResult result = check("100.00");

    assertThat(result.passed()).isEqualTo(passed);
    if (!passed) {
      assertThat(result.reason()).contains(level.equals("BASIC") ? "5000.00" : "30000.00");
    }
  }

  @ParameterizedTest
  @CsvSource({
      "2026-12-13T21:59:59Z, 2026-12-12T22:00:00Z",
      "2026-12-13T22:00:00Z, 2026-12-13T22:00:00Z",
      "2026-07-01T21:30:00Z, 2026-07-01T21:00:00Z"}) // summer time in Egypt
  void dayStartsAtMidnightInCairo(Instant now, Instant start) {
    checkAt(now, "100.00");

    verify(history).billsSince(CUSTOMER, start);
  }

  @Test
  void fifthAttemptInOneMinutePasses() {
    when(history.attemptsSince(CUSTOMER, NOW.minusSeconds(60))).thenReturn(5);

    assertThat(check("100.00").passed()).isTrue();
    verify(wallets, never()).restrict(any(), any(), any(), any(), any());
  }

  @Test
  void sixthAttemptInOneMinuteBlocksTheWalletForTenMinutes() {
    when(history.attemptsSince(CUSTOMER, NOW.minusSeconds(60))).thenReturn(6);

    assertThat(check("100.00")).isEqualTo(
        new FraudResult(false, "more than 5 payments in 60 seconds, blocked for 10 minutes"));
    verify(wallets).restrict(eq(WALLET), eq(RestrictionReason.VELOCITY), anyString(), isNull(),
        eq(NOW.plusSeconds(600)));
  }

  @Test
  void refusalIsAuditedWithItsRule() {
    check("4.99");

    verify(audit).record(anyString(), eq("REFUSE_PAYMENT"), eq("CUSTOMER"),
        eq(CUSTOMER.toString()), contains("AmountLimitCheck"), eq(money("4.99")), eq("REFUSED"));
  }
}
