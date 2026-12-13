package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A customer's earlier payments, for the fraud checks. Includes the one being checked. */
public interface PaymentHistory {

  /** Total of the bills, without fees and without rejected, failed or refunded payments. */
  BigDecimal billsSince(UUID customerId, Instant since);

  /** Number of payments the customer tried to make, rejected ones too. */
  int attemptsSince(UUID customerId, Instant since);
}
