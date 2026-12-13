package com.paylink.paylink.paymentprocessing;

/** An idempotency key that was already used for a payment with different data. */
public class IdempotencyConflictException extends RuntimeException {

  /** Creates the exception with a readable message. */
  public IdempotencyConflictException(String message) {
    super(message);
  }
}
