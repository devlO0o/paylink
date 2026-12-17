package com.paylink.paylink.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The comparison result for a settlement day, including a clean day. */
record ReconciliationReport(UUID id, LocalDate day, int matched, int paylinkCount,
    int billerCount, List<ReconciliationDiscrepancy> discrepancies) {

  ReconciliationReport {
    discrepancies = List.copyOf(discrepancies);
  }
}
