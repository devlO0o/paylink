package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.VerificationLevel;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.PaymentHistory;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * The bills of one day, without fees, cannot exceed the limit of the customer's level (AC-16-B).
 * Payments still waiting count too, so payments at the same moment never exceed the limit together.
 */
class DailyLimitCheck extends FraudCheckHandler {

  private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

  private final WalletService wallets;
  private final PaymentHistory history;
  private final PaymentLimitsRepository limits;
  private final Clock clock;

  DailyLimitCheck(WalletService wallets, PaymentHistory history, PaymentLimitsRepository limits,
      Clock clock) {
    this.wallets = wallets;
    this.history = history;
    this.limits = limits;
    this.clock = clock;
  }

  @Override
  Optional<Refusal> check(PaymentToCheck payment) {
    LimitValues values = limits.current().getValues();
    VerificationLevel level = wallets.getCustomer(payment.customerId()).getLevel();
    BigDecimal limit = switch (level) {
      case BASIC -> values.basicDaily();
      case VERIFIED -> values.verifiedDaily();
    };
    Instant today = LocalDate.ofInstant(clock.instant(), CAIRO).atStartOfDay(CAIRO).toInstant();
    // the history already includes this payment
    if (history.billsSince(payment.customerId(), today).compareTo(limit) > 0) {
      return Optional.of(new Refusal("DailyLimitCheck",
          "the daily limit of " + limit + " EGP would be exceeded"));
    }
    return passOn(payment);
  }
}
