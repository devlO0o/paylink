
package com.paylink.paylink.reconciliation;

import java.util.UUID;

/** A difference that requires investigation rather than an automatic payment change. */
record ReconciliationDiscrepancy(UUID id, String reference, Kind kind, Priority priority,
    SettlementEntry paylink, SettlementEntry biller) {

  /** The types of differences in the two settlement lists. */
  enum Kind {
    MISSING_IN_PAYLINK,
    MISSING_IN_BILLER,
    STATUS_MISMATCH,
    AMOUNT_MISMATCH,
    SERVICE_MISMATCH,
    UNRESOLVED_PAYMENT
  }

  /** Support review priority. */
  enum Priority {
    NORMAL, HIGH
  }
}
