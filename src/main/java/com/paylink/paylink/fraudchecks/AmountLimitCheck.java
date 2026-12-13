package com.paylink.paylink.fraudchecks;

import java.util.Optional;

/** One bill must be between the minimum and the maximum, both included (AC-16-B). */
class AmountLimitCheck extends FraudCheckHandler {

  private final PaymentLimitsRepository limits;

  AmountLimitCheck(PaymentLimitsRepository limits) {
    this.limits = limits;
  }

  @Override
  Optional<Refusal> check(PaymentToCheck payment) {
    LimitValues values = limits.current().getValues();
    if (payment.billAmount().compareTo(values.minPayment()) < 0
        || payment.billAmount().compareTo(values.maxPayment()) > 0) {
      return Optional.of(new Refusal("AmountLimitCheck", "amount must be between "
          + values.minPayment() + " and " + values.maxPayment() + " EGP"));
    }
    return passOn(payment);
  }
}
