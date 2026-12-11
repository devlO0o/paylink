package com.paylink.paylink.paymentprocessing;

/** Waiting for the answer of the biller. */
class SentToBillerState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.SENT_TO_BILLER;
  }

  @Override
  void confirm(Payment payment, String billerRef) {
    payment.changeState(new CompletedState());
  }

  @Override
  void refuse(Payment payment, String reason) {
    payment.changeState(new FailedState());
  }

  @Override
  void timeout(Payment payment) {
    payment.changeState(new UnknownState());
  }
}
