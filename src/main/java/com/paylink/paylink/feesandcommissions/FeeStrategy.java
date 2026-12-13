package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;

/** One way to calculate the service fee of a bill (Strategy pattern). */
interface FeeStrategy {

  /** The fee for a bill, with at most 2 decimals. */
  BigDecimal calculate(BigDecimal amount);
}
