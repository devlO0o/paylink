
package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.contract.BillerResultReceived;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class NetCoBatchJobTest {

  private static final String BATCH = "NETCO-2026-12-17-test";

  @Autowired
  JdbcTemplate jdbc;

  @Autowired
  PlatformTransactionManager transactionManager;

  @TempDir
  Path tempDir;

  private NetCoBatchJob job;
  private ApplicationEventPublisher events;

  @BeforeEach
  void setUp() {
    events = mock(ApplicationEventPublisher.class);

    jdbc.update("""
        INSERT INTO netco_batch
          (batch_id, created_at, file_written, results_processed)
        VALUES (?, now(), true, false)
        """, BATCH);

    jdbc.update("""
        INSERT INTO netco_payment_queue
          (reference, account_number, bill_amount, queued_at, batch_id)
        VALUES
          ('PAY001', '12345678', 50.00, now(), ?),
          ('PAY002', '87654321', 75.00, now(), ?)
        """, BATCH, BATCH);

    job = new NetCoBatchJob(
        jdbc,
        new TransactionTemplate(transactionManager),
        events,
        new NetCoBatchSettings(
            tempDir.resolve("out"),
            tempDir.resolve("in"),
            "0 0 1 * * *",
            "0 30 6 * * *"),
        Clock.systemUTC());
  }

  @Test
  void partialResultsMustNotCompleteBatch() throws Exception {
    Path file = writeResult("PAY001", "COMPLETED", "PROV001", "");

    job.processResultFile(file);

    assertThat(resultReceived("PAY001")).isTrue();
    assertThat(resultReceived("PAY002")).isFalse();
    assertThat(batchProcessed()).isFalse();

    verify(events).publishEvent(
        org.mockito.ArgumentMatchers.any(BillerResultReceived.class));
  }

  @Test
  void identicalRepeatedResultMustNotBeAppliedTwice() throws Exception {
    Path file = writeResult("PAY001", "COMPLETED", "PROV001", "");

    job.processResultFile(file);
    job.processResultFile(file);

    assertThat(resultReceived("PAY001")).isTrue();
    assertThat(batchProcessed()).isFalse();

    verify(events, times(1)).publishEvent(
        org.mockito.ArgumentMatchers.any(BillerResultReceived.class));
  }

  @Test
  void conflictingRepeatedResultMustBeRejected() throws Exception {
    job.processResultFile(
        writeResult("PAY001", "COMPLETED", "PROV001", ""));

    Path conflicting = writeResult(
        "PAY001", "COMPLETED", "PROV999", "");

    assertThatThrownBy(() -> job.processResultFile(conflicting))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Conflicting result");

    assertThat(jdbc.queryForObject("""
        SELECT result_provider_reference
        FROM netco_payment_queue
        WHERE reference = 'PAY001'
        """, String.class)).isEqualTo("PROV001");
  }

  @Test
  void batchCompletesOnlyAfterAllPaymentsReceiveResults() throws Exception {
    job.processResultFile(
        writeResult("PAY001", "COMPLETED", "PROV001", ""));

    assertThat(batchProcessed()).isFalse();

    job.processResultFile(
        writeResult("PAY002", "FAILED", "", "Payment rejected"));

    assertThat(batchProcessed()).isTrue();
    assertThat(resultReceived("PAY001")).isTrue();
    assertThat(resultReceived("PAY002")).isTrue();
  }

  private Path writeResult(
      String reference,
      String status,
      String providerReference,
      String reason) throws Exception {

    Path file = tempDir.resolve(
        reference + "-" + status + "-" + providerReference + ".csv");

    Files.writeString(file,
        "batch_id,reference,status,provider_reference,reason\n"
            + BATCH + "," + reference + "," + status + ","
            + providerReference + "," + reason + "\n");

    return file;
  }

  private boolean resultReceived(String reference) {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT result_received
        FROM netco_payment_queue
        WHERE reference = ?
        """, Boolean.class, reference));
  }

  private boolean batchProcessed() {
    return Boolean.TRUE.equals(jdbc.queryForObject("""
        SELECT results_processed
        FROM netco_batch
        WHERE batch_id = ?
        """, Boolean.class, BATCH));
  }
}
