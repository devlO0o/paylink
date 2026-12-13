package com.paylink.paylink.contract;

/** The 4 possible answers of a biller. */
public enum BillerResult {
  CONFIRMED,
  REFUSED,
  TIMEOUT,
  ACCEPTED_PENDING
}
