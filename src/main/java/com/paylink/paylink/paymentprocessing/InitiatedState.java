package com.paylink.paylink.paymentprocessing;

/** A new payment, before the fraud checks and the hold. */
class InitiatedState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.INITIATED;
  }

  @Override
  PaymentState holdFunds() {
    return new FundsHeldState();
  }

  @Override
  PaymentState reject(String reason) {
    return new RejectedState();
  }
}
