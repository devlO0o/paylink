package com.paylink.paylink.reconciliation;

import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Compares settlement records and resolves matching unknown payments through the payment core. */
@Service
class DailyReconciliation {

  private final ReconciliationReportStore store;
  private final PendingPaymentStore pending;
  private final JdbcTemplate jdbc;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final ZoneId zone;
  private final ReconciliationService comparison = new ReconciliationService();

  DailyReconciliation(ReconciliationReportStore store, PendingPaymentStore pending,
      JdbcTemplate jdbc, ApplicationEventPublisher events, Clock clock,
      @Value("${paylink.reconciliation.zone:Africa/Cairo}") String zone) {
    this.store = store;
    this.pending = pending;
    this.jdbc = jdbc;
    this.events = events;
    this.clock = clock;
    this.zone = ZoneId.of(zone);
  }

  /** Saves the report and resolves only matching, authoritative settlement records. */
  @Transactional
  public ReconciliationReport run(LocalDate day, List<SettlementEntry> settlement) {
    final Map<String, SettlementEntry> remote = new HashMap<>();
    for (SettlementEntry entry : settlement) {
      if (entry.status() == SettlementEntry.Status.UNKNOWN
          || remote.putIfAbsent(entry.reference(), entry) != null) {
        throw new IllegalArgumentException("invalid or duplicate settlement entry");
      }
    }
    jdbc.execute("LOCK TABLE reconciliation_pending IN SHARE ROW EXCLUSIVE MODE");
    final var end = day.plusDays(1).atStartOfDay(zone).toInstant();
    final Map<String, SettlementEntry> local = new HashMap<>();
    for (SettlementEntry entry : store.finishedBetween(day.atStartOfDay(zone).toInstant(), end)) {
      local.put(entry.reference(), entry);
    }
    for (var item : pending.unresolvedBefore(end)) {
      if (!local.containsKey(item.reference())) {
        SettlementEntry entry = resolve(item, remote.get(item.reference()));
        local.put(entry.reference(), entry);
      }
    }
    ReconciliationReport report = comparison.compare(day, new ArrayList<>(local.values()),
        settlement);
    store.save(report, clock.instant());
    return report;
  }

  private SettlementEntry resolve(PendingPaymentStore.PendingPayment item,
      SettlementEntry remote) {
    // Read and lock the authoritative payment, not just an eventually consistent event snapshot.
    List<SettlementEntry> current = jdbc.query("""
        SELECT reference, service_id, bill_amount, status FROM payment
        WHERE id = ? AND reference = ? FOR UPDATE
        """, (rs, row) -> new SettlementEntry(rs.getString("reference"),
        rs.getObject("service_id", java.util.UUID.class), rs.getBigDecimal("bill_amount"),
        reportStatus(rs.getString("status"))), item.paymentId(), item.reference());
    if (current.isEmpty()) {
      return new SettlementEntry(item.reference(), item.serviceId(), item.billAmount(),
          SettlementEntry.Status.UNKNOWN);
    }
    SettlementEntry entry = current.getFirst();
    if (entry.status() != SettlementEntry.Status.UNKNOWN || remote == null
        || !entry.serviceId().equals(remote.serviceId())
        || entry.billAmount().compareTo(remote.billAmount()) != 0) {
      return entry;
    }
    // The CSV has no provider receipt; do not fabricate one.
    BillerResponse answer = remote.status() == SettlementEntry.Status.COMPLETED
        ? new BillerResponse(BillerResult.CONFIRMED, null, null)
        : new BillerResponse(BillerResult.REFUSED, null, "biller settlement confirmed failure");
    events.publishEvent(new BillerResultReceived(entry.reference(), answer));
    return remote;
  }

  private static SettlementEntry.Status reportStatus(String status) {
    return switch (status) {
      case "COMPLETED" -> SettlementEntry.Status.COMPLETED;
      case "FAILED", "REFUNDED" -> SettlementEntry.Status.FAILED;
      case "UNKNOWN" -> SettlementEntry.Status.UNKNOWN;
      default -> throw new IllegalStateException("unexpected pending payment status: " + status);
    };
  }
}
