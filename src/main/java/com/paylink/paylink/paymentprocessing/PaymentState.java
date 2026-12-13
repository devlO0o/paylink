package com.paylink.paylink.paymentprocessing;

/** Refuses every event; each state allows its own events by returning the next state. */
abstract class PaymentState {

  abstract PaymentStatus status();

  PaymentState holdFunds() {
    throw notAllowed("holdFunds");
  }

  PaymentState reject(String reason) {
    throw notAllowed("reject");
  }

  PaymentState sendToBiller() {
    throw notAllowed("sendToBiller");
  }

  PaymentState confirm(String billerRef) {
    throw notAllowed("confirm");
  }

  PaymentState refuse(String reason) {
    throw notAllowed("refuse");
  }

  PaymentState timeout() {
    throw notAllowed("timeout");
  }

  PaymentState refund() {
    throw notAllowed("refund");
  }

  private IllegalTransitionException notAllowed(String event) {
    return new IllegalTransitionException(
        event + " is not allowed when the payment is " + status());
  }
}
