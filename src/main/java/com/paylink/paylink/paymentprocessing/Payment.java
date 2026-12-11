package com.paylink.paylink.paymentprocessing;

/** One bill payment and the state it is in. */
public class Payment {

  private PaymentStatus status = PaymentStatus.INITIATED;

  public PaymentStatus getStatus() {
    return status;
  }

  /** Fraud checks passed and the wallet has enough funds. */
  public void holdFunds() {
    if (status != PaymentStatus.INITIATED) {
      throw notAllowed("holdFunds");
    }
    status = PaymentStatus.FUNDS_HELD;
  }

  /** Fraud check failed or funds are insufficient. */
  public void reject(String reason) {
    if (status != PaymentStatus.INITIATED) {
      throw notAllowed("reject");
    }
    status = PaymentStatus.REJECTED;
  }

  /** Request sent to the biller. */
  public void sendToBiller() {
    if (status != PaymentStatus.FUNDS_HELD) {
      throw notAllowed("sendToBiller");
    }
    status = PaymentStatus.SENT_TO_BILLER;
  }

  /** Biller confirmed the payment. */
  public void confirm(String billerRef) {
    if (status != PaymentStatus.SENT_TO_BILLER && status != PaymentStatus.UNKNOWN) {
      throw notAllowed("confirm");
    }
    status = PaymentStatus.COMPLETED;
  }

  /** Biller refused, or reconciliation found no payment. */
  public void refuse(String reason) {
    if (status != PaymentStatus.SENT_TO_BILLER && status != PaymentStatus.UNKNOWN) {
      throw notAllowed("refuse");
    }
    status = PaymentStatus.FAILED;
  }

  /** No answer from the biller within the timeout. */
  public void timeout() {
    if (status != PaymentStatus.SENT_TO_BILLER) {
      throw notAllowed("timeout");
    }
    status = PaymentStatus.UNKNOWN;
  }

  /** Hold released back to the wallet. Only a failed payment can be refunded, never an unknown. */
  public void refund() {
    if (status != PaymentStatus.FAILED) {
      throw notAllowed("refund");
    }
    status = PaymentStatus.REFUNDED;
  }

  private IllegalTransitionException notAllowed(String event) {
    return new IllegalTransitionException(event + " is not allowed when the payment is " + status);
  }
}
