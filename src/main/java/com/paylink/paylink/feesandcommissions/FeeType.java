package com.paylink.paylink.feesandcommissions;

/** How a category's fee is calculated. An admin changes the values, never the type. */
enum FeeType {
  FIXED,
  PERCENTAGE,
  TIERED
}
