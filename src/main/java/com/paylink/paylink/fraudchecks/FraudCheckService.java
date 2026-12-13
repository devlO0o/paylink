package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.FraudChain;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentHistory;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Builds the chain in the order of the class diagram and records every refusal. */
@Service
@EnableConfigurationProperties(VelocityRule.class)
class FraudCheckService implements FraudChain {

  private final FraudCheckHandler first;
  private final AuditLog audit;

  FraudCheckService(WalletService wallets, PaymentHistory history,
      PaymentLimitsRepository limits, VelocityRule velocity, AuditLog audit, Clock clock) {
    this.audit = audit;
    this.first = new BlockedAccountCheck(wallets);
    first.setNext(new AmountLimitCheck(limits))
        .setNext(new DailyLimitCheck(wallets, history, limits, clock))
        .setNext(new VelocityCheck(wallets, history, velocity, clock));
  }

  @Override
  @Transactional
  public FraudResult check(UUID customerId, UUID walletId, BigDecimal billAmount,
      BigDecimal totalAmount) {
    Optional<Refusal> refusal = first.check(new PaymentToCheck(customerId, walletId, billAmount));
    if (refusal.isEmpty()) {
      return new FraudResult(true, null);
    }
    String reason = refusal.get().reason();
    audit.record(Actors.current(), "REFUSE_PAYMENT", "CUSTOMER", customerId.toString(),
        refusal.get().rule() + ": " + reason, billAmount, "REFUSED");
    return new FraudResult(false, reason);
  }
}
