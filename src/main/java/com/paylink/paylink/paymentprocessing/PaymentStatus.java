package com.paylink.paylink.paymentprocessing;

/** The 8 payment states of brief section 2.5. */
public enum PaymentStatus {
  INITIATED,
  FUNDS_HELD,
  SENT_TO_BILLER,
  UNKNOWN,
  COMPLETED,
  FAILED,
  REJECTED,
  REFUNDED
}
