package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;

/** A low fee up to and including the threshold, a high fee above it (internet). */
record TieredFeeStrategy(BigDecimal threshold, BigDecimal lowFee, BigDecimal highFee)
    implements FeeStrategy {

  @Override
  public BigDecimal calculate(BigDecimal amount) {
    return amount.compareTo(threshold) <= 0 ? lowFee : highFee;
  }
}
