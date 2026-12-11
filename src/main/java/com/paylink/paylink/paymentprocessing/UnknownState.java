package com.paylink.paylink.paymentprocessing;

/** The biller did not answer in time. Never refunds by itself. */
class UnknownState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.UNKNOWN;
  }

  @Override
  void confirm(Payment payment, String billerRef) {
    payment.changeState(new CompletedState());
  }

  @Override
  void refuse(Payment payment, String reason) {
    payment.changeState(new FailedState());
  }
}
