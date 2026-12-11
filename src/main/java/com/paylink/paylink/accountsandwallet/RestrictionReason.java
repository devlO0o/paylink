package com.paylink.paylink.accountsandwallet;

/** Why a wallet is restricted: admin freeze (FR-09), support block (AC-09-C) or velocity. */
public enum RestrictionReason {
  ADMIN_FREEZE,
  SUPPORT_BLOCK,
  VELOCITY
}
