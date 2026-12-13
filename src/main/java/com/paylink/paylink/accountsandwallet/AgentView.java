package com.paylink.paylink.accountsandwallet;

import java.math.BigDecimal;
import java.util.UUID;

/** An agent as the agent and the admin see it. */
record AgentView(UUID id, String shopName, String terminalId, boolean active,
    BigDecimal allowance) {

  static AgentView of(Agent agent) {
    return new AgentView(agent.getId(), agent.getShopName(), agent.getTerminalId(),
        agent.isActive(), agent.getAllowance());
  }
}
