package com.paylink.paylink.reconciliation;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Compares a complete daily settlement against the local projection and saves the result. */
@Service
class DailyReconciliation {

  private final ReconciliationReportStore store;
  private final Clock clock;
  private final ZoneId zone;
  private final ReconciliationService comparison = new ReconciliationService();

  DailyReconciliation(ReconciliationReportStore store, Clock clock,
      @Value("${paylink.reconciliation.zone:Africa/Cairo}") String zone) {
    this.store = store;
    this.clock = clock;
    this.zone = ZoneId.of(zone);
  }

  /** Saves the report and all its discrepancies atomically, including clean reports. */
  @Transactional
  public ReconciliationReport run(LocalDate day, List<SettlementEntry> settlement) {
    List<SettlementEntry> local = store.finishedBetween(day.atStartOfDay(zone).toInstant(),
        day.plusDays(1).atStartOfDay(zone).toInstant());
    ReconciliationReport report = comparison.compare(day, local, settlement);
    store.save(report, clock.instant());
    return report;
  }
}
