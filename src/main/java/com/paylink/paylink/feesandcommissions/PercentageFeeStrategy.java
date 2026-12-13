package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** A percentage of the bill, but never less than a minimum (mobile top-up). */
record PercentageFeeStrategy(BigDecimal percent, BigDecimal minimumFee) implements FeeStrategy {

  @Override
  public BigDecimal calculate(BigDecimal amount) {
    return amount.multiply(percent).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
        .max(minimumFee);
  }
}
