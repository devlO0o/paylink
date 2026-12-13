package com.paylink.paylink.paymentprocessing;

/** The biller refused, the money is still held. */
class FailedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.FAILED;
  }

  @Override
  PaymentState refund() {
    return new RefundedState();
  }
}
