package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.WalletService;
import java.util.Optional;

/** A frozen or blocked wallet cannot pay (AC-16-C). */
class BlockedAccountCheck extends FraudCheckHandler {

  private final WalletService wallets;

  BlockedAccountCheck(WalletService wallets) {
    this.wallets = wallets;
  }

  @Override
  Optional<Refusal> check(PaymentToCheck payment) {
    if (wallets.isRestricted(payment.walletId())) {
      return Optional.of(new Refusal("BlockedAccountCheck", "wallet is frozen or blocked"));
    }
    return passOn(payment);
  }
}
