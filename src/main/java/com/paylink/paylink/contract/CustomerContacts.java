package com.paylink.paylink.contract;

import java.util.UUID;

/** Where a customer can be reached. Implemented by Accounts and Wallet. */
public interface CustomerContacts {

  /** The customer's phone. Throws WalletException when there is no such customer. */
  String phoneOf(UUID customerId);
}
