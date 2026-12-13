package com.paylink.paylink.fraudchecks;

import java.util.Optional;

/** One link of the fraud chain (Chain of Responsibility). Each link only knows its own rule. */
abstract class FraudCheckHandler {

  private FraudCheckHandler next;

  /** Adds the link after this one and returns it, so links can be added in a row. */
  FraudCheckHandler setNext(FraudCheckHandler next) {
    this.next = next;
    return next;
  }

  /** The first link that refuses stops the chain. Empty when every link agrees. */
  final Optional<Refusal> check(PaymentToCheck payment) {
    Optional<String> reason = refuse(payment);
    if (reason.isPresent()) {
      return Optional.of(new Refusal(getClass().getSimpleName(), reason.get()));
    }
    return next == null ? Optional.empty() : next.check(payment);
  }

  /** The reason the customer sees, or empty when this rule has nothing against the payment. */
  abstract Optional<String> refuse(PaymentToCheck payment);
}
