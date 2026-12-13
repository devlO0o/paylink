package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/** The agent's share of the service fee (AC-06-D). */
@Component
class CommissionPolicy {

  private static final BigDecimal AGENT_SHARE = new BigDecimal("0.40");

  BigDecimal commissionFor(BigDecimal fee) {
    return fee.multiply(AGENT_SHARE).setScale(2, RoundingMode.HALF_UP);
  }
}
