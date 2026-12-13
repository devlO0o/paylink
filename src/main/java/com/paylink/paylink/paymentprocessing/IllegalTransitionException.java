package com.paylink.paylink.paymentprocessing;

/** An event that is not allowed in the payment's current state. */
public class IllegalTransitionException extends RuntimeException {

  /** Creates the exception with a readable message. */
  public IllegalTransitionException(String message) {
    super(message);
  }
}
