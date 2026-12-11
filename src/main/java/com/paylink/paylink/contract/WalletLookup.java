package com.paylink.paylink.contract;

import java.util.UUID;

/** Finds wallet ids. Throws WalletException when there is no such wallet. */
public interface WalletLookup {

  /** The wallet the customer pays from. */
  UUID customerWallet(UUID customerId);

  /** The wallet that gets the agent's commission. */
  UUID agentWallet(UUID agentId);

  /** PayLink's own wallet, which gets the service fee. */
  UUID feeIncomeWallet();
}
