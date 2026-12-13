package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

/** Wraps the regular fee: free from the start up to, but not including, the end (AC-29-C). */
record PromotionFeeStrategy(FeeStrategy regular, Instant startsAt, Instant endsAt, Clock clock)
    implements FeeStrategy {

  @Override
  public BigDecimal calculate(BigDecimal amount) {
    Instant now = clock.instant();
    boolean running = !now.isBefore(startsAt) && now.isBefore(endsAt);
    return running ? BigDecimal.ZERO : regular.calculate(amount);
  }
}
