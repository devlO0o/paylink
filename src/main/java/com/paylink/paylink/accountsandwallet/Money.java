package com.paylink.paylink.accountsandwallet;

import java.math.BigDecimal;

/** The one rule for money values that come from outside. */
public final class Money {

  private static final int MAX_WHOLE_DIGITS = 17; // NUMERIC(19,2) holds no more

  private Money() {
  }

  /** True for 0 or more, with at most 2 decimals, that fits a money column. */
  public static boolean isValid(BigDecimal value) {
    return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2
        && value.precision() - value.scale() <= MAX_WHOLE_DIGITS;
  }
}
