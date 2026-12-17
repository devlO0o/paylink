package com.paylink.paylink.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.TestcontainersConfiguration;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Tests daily report persistence and the settlement conflict in HC-07. */
@SpringBootTest(properties = "paylink.reconciliation.zone=Africa/Cairo")
@Import(TestcontainersConfiguration.class)
@Transactional
class DailyReconciliationTest {

  private static final UUID SERVICE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
  private static final LocalDate DAY = LocalDate.of(2000, 1, 15);
  private static final ZoneId ZONE = ZoneId.of("Africa/Cairo");

  @Autowired
  private DailyReconciliation reconciliation;

  @Autowired
  private JdbcTemplate jdbc;

  @Test
  void failedPaymentInSettlementIsFlaggedWithoutChangingIt() throws Exception {
    String reference = "P-" + UUID.randomUUID();
    insert(reference, DAY, "FAILED");
    String csv = "reference,service_id,bill_amount,status\n"
        + reference + "," + SERVICE + ",350.00,COMPLETED\n";

    ReconciliationReport report = reconciliation.run(DAY,
        SettlementFileReader.read(new StringReader(csv)));

    assertThat(report.discrepancies()).singleElement().satisfies(difference -> {
      assertThat(difference.kind()).isEqualTo(ReconciliationDiscrepancy.Kind.STATUS_MISMATCH);
      assertThat(difference.priority()).isEqualTo(ReconciliationDiscrepancy.Priority.HIGH);
    });
    assertThat(jdbc.queryForObject("""
        SELECT count(*) FROM reconciliation_discrepancy
        WHERE report_id = ? AND reference = ? AND kind = 'STATUS_MISMATCH'
          AND priority = 'HIGH' AND review_status = 'OPEN'
        """, Integer.class, report.id(), reference)).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT status FROM reconciliation_payment WHERE reference = ?",
        String.class, reference)).isEqualTo("FAILED");
  }

  @Test
  void cleanReportIsSavedAndOtherDaysAreExcluded() {
    String reference = "P-" + UUID.randomUUID();
    insert(reference, DAY, "COMPLETED");
    insert("P-" + UUID.randomUUID(), DAY.plusDays(1), "COMPLETED");
    SettlementEntry entry = new SettlementEntry(reference, SERVICE, new BigDecimal("350.00"),
        SettlementEntry.Status.COMPLETED);

    ReconciliationReport report = reconciliation.run(DAY, List.of(entry));

    assertThat(report.matched()).isEqualTo(1);
    assertThat(report.discrepancies()).isEmpty();
    assertThat(jdbc.queryForObject("SELECT matched FROM reconciliation_report WHERE id = ?",
        Integer.class, report.id())).isEqualTo(1);
  }

  private void insert(String reference, LocalDate day, String status) {
    jdbc.update("""
        INSERT INTO reconciliation_payment
          (payment_id, reference, service_id, bill_amount, status, finished_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """, UUID.randomUUID(), reference, SERVICE, new BigDecimal("350.00"), status,
        Timestamp.from(day.atStartOfDay(ZONE).toInstant()));
  }
}
