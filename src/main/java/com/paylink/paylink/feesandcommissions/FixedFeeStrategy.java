package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;

/** The same fee for every amount (electricity and water). */
record FixedFeeStrategy(BigDecimal fee) implements FeeStrategy {

  @Override
  public BigDecimal calculate(BigDecimal amount) {
    return fee;
  }
}
