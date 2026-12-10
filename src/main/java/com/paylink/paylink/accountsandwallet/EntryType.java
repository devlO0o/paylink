package com.paylink.paylink.accountsandwallet;

/** Kind of money movement recorded in the ledger. */
public enum EntryType {
  TOP_UP,
  HOLD,
  RELEASE,
  CAPTURE,
  FEE_INCOME,
  COMMISSION,
  REFUND
}
