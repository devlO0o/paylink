package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.UUID;

/** Runs the fraud checks. The payment is already saved, so it must not be counted twice. */
public interface FraudChain {

  /** Runs all the checks; the first one that fails gives the reason. */
  FraudResult check(UUID customerId, UUID walletId, BigDecimal billAmount,
      BigDecimal totalAmount);
}
