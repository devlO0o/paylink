package com.paylink.paylink.paymentprocessing;

/** One bill payment and the state it is in. */
public class Payment {

  private PaymentState state = new InitiatedState();

  public PaymentStatus getStatus() {
    return state.status();
  }

  /** Fraud checks passed and the wallet has enough funds. */
  public void holdFunds() {
    state = state.holdFunds();
  }

  /** Fraud check failed or funds are insufficient. */
  public void reject(String reason) {
    state = state.reject(reason);
  }

  /** Request sent to the biller. */
  public void sendToBiller() {
    state = state.sendToBiller();
  }

  /** Biller confirmed the payment. */
  public void confirm(String billerRef) {
    state = state.confirm(billerRef);
  }

  /** Biller refused, or reconciliation found no payment. */
  public void refuse(String reason) {
    state = state.refuse(reason);
  }

  /** No answer from the biller within the timeout. */
  public void timeout() {
    state = state.timeout();
  }

  /** Hold released back to the wallet. Only a failed payment can be refunded, never an unknown. */
  public void refund() {
    state = state.refund();
  }
}
