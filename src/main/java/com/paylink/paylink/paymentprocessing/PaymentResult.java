package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.util.UUID;

/** What the customer gets back about a payment. */
public record PaymentResult(UUID paymentId, String reference, PaymentStatus status, String reason,
    BigDecimal amount, BigDecimal fee, BigDecimal total) {

  static PaymentResult of(Payment payment) {
    String reason = switch (payment.getStatus()) {
      case COMPLETED -> "payment completed";
      case REJECTED, FAILED, REFUNDED -> payment.getFailureReason();
      case INITIATED, FUNDS_HELD, SENT_TO_BILLER, UNKNOWN -> "payment is being processed";
    };
    return new PaymentResult(payment.getId(), payment.getReference(), payment.getStatus(), reason,
        payment.getBillAmount(), payment.getFeeAmount(), payment.getTotalAmount());
  }
}
