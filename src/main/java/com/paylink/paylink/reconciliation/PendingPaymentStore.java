
package com.paylink.paylink.reconciliation;

import com.paylink.paylink.contract.PaymentEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Keeps unresolved payments available for settlement reconciliation. */
@Repository
class PendingPaymentStore {

  private final JdbcTemplate jdbc;

  PendingPaymentStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  void remember(PaymentEvent event) {
    jdbc.update("""
        INSERT INTO reconciliation_pending
          (payment_id, reference, service_id, bill_amount, unknown_at)
        SELECT ?, ?, ?, ?, ?
        WHERE NOT EXISTS (
          SELECT 1 FROM reconciliation_payment WHERE payment_id = ?
        )
        ON CONFLICT (payment_id) DO NOTHING
        """, event.paymentId(), event.reference(), event.serviceId(),
        event.billAmount(), java.sql.Timestamp.from(event.occurredAt()),
        event.paymentId());
  }

  void remove(UUID paymentId) {
    jdbc.update("""
        DELETE FROM reconciliation_pending WHERE payment_id = ?
        """, paymentId);
  }

  List<PendingPayment> unresolvedBefore(Instant end) {
    return jdbc.query("""
        SELECT payment_id, reference, service_id, bill_amount
        FROM reconciliation_pending
        WHERE unknown_at < ?
        ORDER BY reference
        """, (rs, row) -> new PendingPayment(
        rs.getObject("payment_id", UUID.class),
        rs.getString("reference"),
        rs.getObject("service_id", UUID.class),
        rs.getBigDecimal("bill_amount")),
        java.sql.Timestamp.from(end));
  }

  record PendingPayment(UUID paymentId, String reference,
      UUID serviceId, BigDecimal billAmount) {
  }
}
