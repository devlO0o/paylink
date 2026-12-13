package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.Money;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** The payment limits in EGP: per day for each level, and for one payment. */
@Embeddable
record LimitValues(BigDecimal basicDaily, BigDecimal verifiedDaily, BigDecimal minPayment,
    BigDecimal maxPayment) {

  /** True when all are above 0 and neither pair is the wrong way around. */
  boolean areValid() {
    return isLimit(basicDaily) && isLimit(verifiedDaily) && isLimit(minPayment)
        && isLimit(maxPayment) && basicDaily.compareTo(verifiedDaily) <= 0
        && minPayment.compareTo(maxPayment) <= 0;
  }

  private static boolean isLimit(BigDecimal value) {
    return Money.isValid(value) && value.signum() > 0;
  }
}
