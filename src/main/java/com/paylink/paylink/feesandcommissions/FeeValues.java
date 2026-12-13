package com.paylink.paylink.feesandcommissions;

import com.paylink.paylink.accountsandwallet.Money;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** The numbers of a fee rule. Only those of its type are set, the others are null. */
@Embeddable
record FeeValues(BigDecimal fixedFee, BigDecimal percent, BigDecimal minFee, BigDecimal threshold,
    BigDecimal lowFee, BigDecimal highFee) {

  private static final BigDecimal HUNDRED = new BigDecimal("100");

  /** True when exactly the numbers of this type are set, and each one is valid. */
  boolean fit(FeeType type) {
    return switch (type) {
      case FIXED -> Money.isValid(fixedFee)
          && equals(new FeeValues(fixedFee, null, null, null, null, null));
      case PERCENTAGE -> Money.isValid(percent) && percent.compareTo(HUNDRED) <= 0
          && Money.isValid(minFee)
          && equals(new FeeValues(null, percent, minFee, null, null, null));
      case TIERED -> Money.isValid(threshold) && Money.isValid(lowFee) && Money.isValid(highFee)
          && equals(new FeeValues(null, null, null, threshold, lowFee, highFee));
    };
  }

  FeeStrategy strategy(FeeType type) {
    return switch (type) {
      case FIXED -> new FixedFeeStrategy(fixedFee);
      case PERCENTAGE -> new PercentageFeeStrategy(percent, minFee);
      case TIERED -> new TieredFeeStrategy(threshold, lowFee, highFee);
    };
  }
}
