package com.paylink.paylink.paymentprocessing;

/** Final: the held money is back in the wallet. */
class RefundedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.REFUNDED;
  }
}
