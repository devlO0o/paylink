package com.paylink.paylink.paymentprocessing;

/** A new payment, before the fraud checks and the hold. */
class InitiatedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.INITIATED;
  }

  @Override
  void holdFunds(Payment payment) {
    payment.changeState(new FundsHeldState());
  }

  @Override
  void reject(Payment payment, String reason) {
    payment.changeState(new RejectedState());
  }
}
