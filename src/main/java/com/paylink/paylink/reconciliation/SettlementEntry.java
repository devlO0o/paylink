
package com.paylink.paylink.reconciliation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;

/** A payment in a settlement or the local payment projection. */
record SettlementEntry(String reference, UUID serviceId, BigDecimal billAmount, Status status) {

  /** Payment statuses used during reconciliation. */
  enum Status {
    COMPLETED, FAILED, UNKNOWN
  }

  SettlementEntry {
    Objects.requireNonNull(reference);
    Objects.requireNonNull(serviceId);
    Objects.requireNonNull(status);
    Objects.requireNonNull(billAmount);
    billAmount = billAmount.setScale(2, RoundingMode.UNNECESSARY);
    if (!reference.matches("[A-Za-z0-9_-]{1,50}") || billAmount.signum() <= 0
        || billAmount.precision() > 19) {
      throw new IllegalArgumentException("invalid settlement entry");
    }
  }
}
