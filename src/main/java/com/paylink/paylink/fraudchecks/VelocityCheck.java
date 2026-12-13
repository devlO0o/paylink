package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.RestrictionReason;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.PaymentHistory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** The 6th attempt within 60 seconds is refused and blocks the wallet (AC-16-C). */
class VelocityCheck extends FraudCheckHandler {

  private static final int MAX_PAYMENTS = 5;
  private static final Duration WINDOW = Duration.ofSeconds(60);
  private static final Duration BLOCK_FOR = Duration.ofMinutes(10);

  private final WalletService wallets;
  private final PaymentHistory history;
  private final Clock clock;

  VelocityCheck(WalletService wallets, PaymentHistory history, Clock clock) {
    this.wallets = wallets;
    this.history = history;
    this.clock = clock;
  }

  @Override
  Optional<Refusal> check(PaymentToCheck payment) {
    Instant now = clock.instant();
    // the history already includes this payment
    if (history.attemptsSince(payment.customerId(), now.minus(WINDOW)) > MAX_PAYMENTS) {
      String reason = "more than " + MAX_PAYMENTS + " payments in " + WINDOW.toSeconds()
          + " seconds, blocked for " + BLOCK_FOR.toMinutes() + " minutes";
      wallets.restrict(payment.walletId(), RestrictionReason.VELOCITY, reason, null,
          now.plus(BLOCK_FOR));
      return Optional.of(new Refusal("VelocityCheck", reason));
    }
    return passOn(payment);
  }
}
