package com.paylink.paylink.paymentprocessing;

/** One bill payment and the state it is in. */
public class Payment {

  private PaymentStatus status = PaymentStatus.INITIATED;

  public PaymentStatus getStatus() {
    return status;
  }

  /** Fraud checks passed and the wallet has enough funds. */
  public void holdFunds() {
    throw new UnsupportedOperationException("not written yet");
  }

  /** Fraud check failed or funds are insufficient. */
  public void reject(String reason) {
    throw new UnsupportedOperationException("not written yet");
  }

  /** Request sent to the biller. */
  public void sendToBiller() {
    throw new UnsupportedOperationException("not written yet");
  }

  /** Biller confirmed the payment. */
  public void confirm(String billerRef) {
    throw new UnsupportedOperationException("not written yet");
  }

  /** Biller refused, or reconciliation found no payment. */
  public void refuse(String reason) {
    throw new UnsupportedOperationException("not written yet");
  }

  /** No answer from the biller within the timeout. */
  public void timeout() {
    throw new UnsupportedOperationException("not written yet");
  }

  /** Hold released back to the wallet. */
  public void refund() {
    throw new UnsupportedOperationException("not written yet");
  }
}
