package com.paylink.paylink.reconciliation;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Reads the local projection and stores reports without touching payments or wallets. */
@Repository
class ReconciliationReportStore {

  private final JdbcTemplate jdbc;

  ReconciliationReportStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  List<SettlementEntry> finishedBetween(Instant start, Instant end) {
    return jdbc.query("""
        SELECT reference, service_id, bill_amount, status
        FROM reconciliation_payment
        WHERE finished_at >= ? AND finished_at < ?
        ORDER BY reference
        """, (rs, row) -> new SettlementEntry(rs.getString("reference"),
        rs.getObject("service_id", UUID.class), rs.getBigDecimal("bill_amount"),
        SettlementEntry.Status.valueOf(rs.getString("status"))),
        Timestamp.from(start), Timestamp.from(end));
  }

  void save(ReconciliationReport report, Instant createdAt) {
    jdbc.update("""
        INSERT INTO reconciliation_report
          (id, settlement_day, created_at, matched, paylink_count, biller_count)
        VALUES (?, ?, ?, ?, ?, ?)
        """, report.id(), report.day(), Timestamp.from(createdAt), report.matched(),
        report.paylinkCount(), report.billerCount());
    for (ReconciliationDiscrepancy difference : report.discrepancies()) {
      saveDifference(report.id(), difference);
    }
  }

  private void saveDifference(UUID reportId, ReconciliationDiscrepancy difference) {
    SettlementEntry local = difference.paylink();
    SettlementEntry remote = difference.biller();
    jdbc.update("""
        INSERT INTO reconciliation_discrepancy
          (id, report_id, reference, kind, priority,
           paylink_service_id, paylink_amount, paylink_status,
           biller_service_id, biller_amount, biller_status)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, difference.id(), reportId, difference.reference(), difference.kind().name(),
        difference.priority().name(),
        local == null ? null : local.serviceId(),
        local == null ? null : local.billAmount(),
        local == null ? null : local.status().name(),
        remote == null ? null : remote.serviceId(),
        remote == null ? null : remote.billAmount(),
        remote == null ? null : remote.status().name());
  }
}
