package com.paylink.paylink.paymentprocessing;

/** Refuses every event; each state overrides only the events it allows. */
abstract class PaymentState {

  abstract PaymentStatus status();

  void holdFunds(Payment payment) {
    throw notAllowed("holdFunds");
  }

  void reject(Payment payment, String reason) {
    throw notAllowed("reject");
  }

  void sendToBiller(Payment payment) {
    throw notAllowed("sendToBiller");
  }

  void confirm(Payment payment, String billerRef) {
    throw notAllowed("confirm");
  }

  void refuse(Payment payment, String reason) {
    throw notAllowed("refuse");
  }

  void timeout(Payment payment) {
    throw notAllowed("timeout");
  }

  void refund(Payment payment) {
    throw notAllowed("refund");
  }

  private IllegalTransitionException notAllowed(String event) {
    return new IllegalTransitionException(
        event + " is not allowed when the payment is " + status());
  }
}
