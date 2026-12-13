package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The agent's share of the service fee (AC-06-D). */
@Component
class CommissionPolicy {

  private final BigDecimal agentShare;

  CommissionPolicy(@Value("${paylink.commission.agent-share}") BigDecimal agentShare) {
    this.agentShare = agentShare;
  }

  BigDecimal commissionFor(BigDecimal fee) {
    return fee.multiply(agentShare).setScale(2, RoundingMode.HALF_UP);
  }
}
