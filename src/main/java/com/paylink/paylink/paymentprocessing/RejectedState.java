package com.paylink.paylink.paymentprocessing;

/** Final: stopped before any money was held. */
class RejectedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.REJECTED;
  }
}
