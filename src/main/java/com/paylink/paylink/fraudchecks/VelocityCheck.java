package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.RestrictionReason;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.PaymentHistory;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/** Too many attempts in a short time are refused and block the wallet (AC-16-C). */
class VelocityCheck extends FraudCheckHandler {

  private final WalletService wallets;
  private final PaymentHistory history;
  private final VelocityRule rule;
  private final Clock clock;

  VelocityCheck(WalletService wallets, PaymentHistory history, VelocityRule rule,
      Clock clock) {
    this.wallets = wallets;
    this.history = history;
    this.rule = rule;
    this.clock = clock;
  }

  @Override
  Optional<String> refuse(PaymentToCheck payment) {
    Instant now = clock.instant();
    // the history already includes this payment
    if (history.attemptsSince(payment.customerId(), now.minus(rule.window()))
        > rule.maxPayments()) {
      String reason = "more than " + rule.maxPayments() + " payments in "
          + rule.window().toSeconds() + " seconds, blocked for "
          + rule.blockFor().toMinutes() + " minutes";
      wallets.restrict(payment.walletId(), RestrictionReason.VELOCITY, reason, null,
          now.plus(rule.blockFor()));
      return Optional.of(reason);
    }
    return Optional.empty();
  }
}
