package com.paylink.paylink.paymentprocessing;

/** The money is held, the biller is not called yet. */
class FundsHeldState extends PaymentState {

  @Override
  PaymentStatus status() {
    return PaymentStatus.FUNDS_HELD;
  }

  @Override
  void sendToBiller(Payment payment) {
    payment.changeState(new SentToBillerState());
  }
}
