package com.paylink.paylink.fraudchecks;

import java.util.Optional;

/** One link of the fraud chain (Chain of Responsibility). */
abstract class FraudCheckHandler {

  private FraudCheckHandler next;

  /** Adds the link after this one and returns it, so links can be added in a row. */
  FraudCheckHandler setNext(FraudCheckHandler next) {
    this.next = next;
    return next;
  }

  /** Refuses the payment, or passes it to the next link. Empty when every link agrees. */
  abstract Optional<Refusal> check(PaymentToCheck payment);

  protected Optional<Refusal> passOn(PaymentToCheck payment) {
    return next == null ? Optional.empty() : next.check(payment);
  }
}
