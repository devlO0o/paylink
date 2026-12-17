package com.paylink.paylink.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.reconciliation.ReconciliationDiscrepancy.Kind;
import com.paylink.paylink.reconciliation.ReconciliationDiscrepancy.Priority;
import com.paylink.paylink.reconciliation.SettlementEntry.Status;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Checks settlement differences and the read-only comparison required by HC-07. */
class ReconciliationServiceTest {

  private static final LocalDate DAY = LocalDate.of(2026, 12, 16);
  private static final UUID SERVICE = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
  private final ReconciliationService service = new ReconciliationService();

  private static SettlementEntry entry(String reference, String amount, Status status) {
    return new SettlementEntry(reference, SERVICE, new BigDecimal(amount), status);
  }

  @Test
  void failedPaymentListedAsCompletedIsFlaggedWithoutChangingIt() {
    SettlementEntry failed = entry("P-1", "350.00", Status.FAILED);
    SettlementEntry completed = entry("P-1", "350.00", Status.COMPLETED);
    ReconciliationReport report = service.compare(DAY, List.of(failed), List.of(completed));
    assertThat(report.matched()).isZero();
    assertThat(report.discrepancies()).singleElement().satisfies(difference -> {
      assertThat(difference.reference()).isEqualTo("P-1");
      assertThat(difference.kind()).isEqualTo(Kind.STATUS_MISMATCH);
      assertThat(difference.priority()).isEqualTo(Priority.HIGH);
      assertThat(difference.paylink().status()).isEqualTo(Status.FAILED);
    });
    assertThat(failed.status()).isEqualTo(Status.FAILED);
  }

  @Test
  void missingEntriesAreFlaggedOnBothSides() {
    ReconciliationReport report = service.compare(DAY,
        List.of(entry("P-1", "50.00", Status.COMPLETED)),
        List.of(entry("P-2", "50.00", Status.COMPLETED)));
    assertThat(report.discrepancies()).extracting(ReconciliationDiscrepancy::kind)
        .containsExactly(Kind.MISSING_IN_BILLER, Kind.MISSING_IN_PAYLINK);
  }

  @Test
  void differentAmountsAndStatusesAreBothReported() {
    ReconciliationReport report = service.compare(DAY,
        List.of(entry("P-1", "50.00", Status.FAILED)),
        List.of(entry("P-1", "51.00", Status.COMPLETED)));
    assertThat(report.discrepancies()).extracting(ReconciliationDiscrepancy::kind)
        .containsExactly(Kind.STATUS_MISMATCH, Kind.AMOUNT_MISMATCH);
  }

  @Test
  void matchingPaymentsProduceCleanReport() {
    ReconciliationReport report = service.compare(DAY,
        List.of(entry("P-1", "50", Status.COMPLETED)),
        List.of(entry("P-1", "50.00", Status.COMPLETED)));
    assertThat(report.matched()).isEqualTo(1);
    assertThat(report.discrepancies()).isEmpty();
    assertThat(service.compare(DAY, List.of(), List.of()).discrepancies()).isEmpty();
  }

  @Test
  void readsSettlementFile() throws Exception {
    String csv = "reference,service_id,bill_amount,status\nP-1," + SERVICE + ",350.00,COMPLETED\n";
    assertThat(SettlementFileReader.read(new StringReader(csv)))
        .containsExactly(entry("P-1", "350.00", Status.COMPLETED));
  }

  @Test
  void rejectsDuplicateReferencesAndInvalidAmounts() {
    String header = "reference,service_id,bill_amount,status\n";
    String row = "P-1," + SERVICE + ",350.00,COMPLETED\n";
    assertThatThrownBy(() -> SettlementFileReader.read(new StringReader(header + row + row)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> SettlementFileReader.read(
        new StringReader(header + row.replace("350.00", "350.001"))))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
