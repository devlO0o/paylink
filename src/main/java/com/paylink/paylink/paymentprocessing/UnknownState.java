package com.paylink.paylink.paymentprocessing;

/** The biller did not answer in time. Never refunds by itself. */
class UnknownState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.UNKNOWN;
  }

  @Override
  PaymentState confirm(String billerRef) {
    return new CompletedState();
  }

  @Override
  PaymentState refuse(String reason) {
    return new FailedState();
  }
}
