package com.paylink.paylink.paymentprocessing;

/** One bill payment and the state it is in. */
public class Payment {

  private PaymentState state = new InitiatedState();

  public PaymentStatus getStatus() {
    return state.status();
  }

  /** Fraud checks passed and the wallet has enough funds. */
  public void holdFunds() {
    state.holdFunds(this);
  }

  /** Fraud check failed or funds are insufficient. */
  public void reject(String reason) {
    state.reject(this, reason);
  }

  /** Request sent to the biller. */
  public void sendToBiller() {
    state.sendToBiller(this);
  }

  /** Biller confirmed the payment. */
  public void confirm(String billerRef) {
    state.confirm(this, billerRef);
  }

  /** Biller refused, or reconciliation found no payment. */
  public void refuse(String reason) {
    state.refuse(this, reason);
  }

  /** No answer from the biller within the timeout. */
  public void timeout() {
    state.timeout(this);
  }

  /** Hold released back to the wallet. Only a failed payment can be refunded, never an unknown. */
  public void refund() {
    state.refund(this);
  }

  void changeState(PaymentState next) {
    state = next;
  }
}
