package com.paylink.paylink.paymentprocessing;

import java.time.Instant;
import java.util.List;

/** What support gets back about a payment: the payment and all its status changes, oldest first. */
public record PaymentDetails(PaymentResult payment, List<StatusChange> history) {

  /** One status change. From is null when the payment was created. */
  public record StatusChange(PaymentStatus from, PaymentStatus to, String event, String reason,
      Instant at) {
  }
}
