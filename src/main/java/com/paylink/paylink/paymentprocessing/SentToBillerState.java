package com.paylink.paylink.paymentprocessing;

/** Waiting for the answer of the biller. */
class SentToBillerState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.SENT_TO_BILLER;
  }

  @Override
  PaymentState confirm(String billerRef) {
    return new CompletedState();
  }

  @Override
  PaymentState refuse(String reason) {
    return new FailedState();
  }

  @Override
  PaymentState timeout() {
    return new UnknownState();
  }
}
