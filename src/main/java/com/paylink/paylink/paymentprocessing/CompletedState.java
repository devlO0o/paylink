package com.paylink.paylink.paymentprocessing;

/** Final: the biller confirmed the payment. */
class CompletedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.COMPLETED;
  }
}
