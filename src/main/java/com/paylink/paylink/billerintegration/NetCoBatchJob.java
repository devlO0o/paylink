
package com.paylink.paylink.billerintegration;

import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Exports stable daily NetCo batches and imports provider result files.
 */
@Component
@EnableConfigurationProperties(NetCoBatchSettings.class)
class NetCoBatchJob {

  private static final Logger log = LoggerFactory.getLogger(NetCoBatchJob.class);

  private static final String OUT_HEADER =
      "batch_id,reference,account_number,amount";

  private static final String IN_HEADER =
      "batch_id,reference,status,provider_reference,reason";

  private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final ApplicationEventPublisher events;
  private final NetCoBatchSettings settings;
  private final Clock clock;

  NetCoBatchJob(
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      ApplicationEventPublisher events,
      NetCoBatchSettings settings,
      Clock clock) {
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.events = events;
    this.settings = settings;
    this.clock = clock;
  }

  @Scheduled(
      cron = "${paylink.billers.netco.export-cron:0 0 1 * * *}",
      zone = "${paylink.reconciliation.zone:Africa/Cairo}")
  void exportDailyBatch() {
    try {
      createBatchIfNeeded();
      writeUnwrittenBatches();
    } catch (RuntimeException | IOException e) {
      log.error("NetCo batch export failed; queued payments remain held", e);
    }
  }

  /**
   * Persist batch identity and row assignment before creating its CSV.
   */
  private void createBatchIfNeeded() {
    transaction.executeWithoutResult(status -> {
      jdbc.execute(
          "LOCK TABLE netco_payment_queue IN SHARE ROW EXCLUSIVE MODE");

      Integer count = jdbc.queryForObject("""
          SELECT count(*)
          FROM netco_payment_queue
          WHERE batch_id IS NULL
          """, Integer.class);

      if (count == null || count == 0) {
        return;
      }

      LocalDate day = LocalDate.now(clock.withZone(CAIRO));
      String batchId = "NETCO-" + day + "-" + UUID.randomUUID();

      jdbc.update("""
          INSERT INTO netco_batch
              (batch_id, created_at, file_written, results_processed)
          VALUES (?, now(), false, false)
          """, batchId);

      jdbc.update("""
          UPDATE netco_payment_queue
          SET batch_id = ?
          WHERE batch_id IS NULL
          """, batchId);
    });
  }

  private void writeUnwrittenBatches() throws IOException {
    Files.createDirectories(settings.outboundDirectory());

    List<String> batches = jdbc.query("""
        SELECT batch_id
        FROM netco_batch
        WHERE file_written = false
        ORDER BY created_at
        """, (rs, row) -> rs.getString("batch_id"));

    for (String batchId : batches) {
      List<QueueRow> rows = jdbc.query("""
          SELECT reference, account_number, bill_amount
          FROM netco_payment_queue
          WHERE batch_id = ?
          ORDER BY reference
          """, (rs, row) -> new QueueRow(
          rs.getString("reference"),
          rs.getString("account_number"),
          rs.getBigDecimal("bill_amount")), batchId);

      if (rows.isEmpty()) {
        continue;
      }

      String fileName = batchId + ".csv";
      Path target = settings.outboundDirectory().resolve(fileName);
      Path temporary = settings.outboundDirectory()
          .resolve(fileName + ".tmp");

      try (BufferedWriter writer = Files.newBufferedWriter(
          temporary, StandardCharsets.UTF_8)) {

        writer.write(OUT_HEADER);
        writer.newLine();

        for (QueueRow row : rows) {
          writer.write(String.join(",",
              batchId,
              row.reference(),
              row.accountNumber(),
              row.amount().toPlainString()));
          writer.newLine();
        }
      }

      moveAtomically(temporary, target);

      jdbc.update("""
          UPDATE netco_batch
          SET file_written = true, file_name = ?
          WHERE batch_id = ?
          """, fileName, batchId);

      log.info("Wrote NetCo batch {} with {} payments",
          batchId, rows.size());
    }
  }

  @Scheduled(
      cron = "${paylink.billers.netco.result-cron:0 30 6 * * *}",
      zone = "${paylink.reconciliation.zone:Africa/Cairo}")
  void importResultFiles() {
    try {
      if (!Files.isDirectory(settings.inboundDirectory())) {
        return;
      }

      try (var paths = Files.list(settings.inboundDirectory())) {
        paths.filter(path ->
                path.getFileName().toString().endsWith(".csv"))
            .sorted()
            .forEach(this::processResultFileSafely);
      }

    } catch (IOException e) {
      log.error("Cannot scan NetCo result directory", e);
    }
  }

  private void processResultFileSafely(Path path) {
    try {
      processResultFile(path);
    } catch (RuntimeException | IOException e) {
      log.error("NetCo result file {} was not accepted",
          path.getFileName(), e);
    }
  }

  /**
   * Validates all rows before processing them.
   * Each payment result is persisted independently.
   * The batch is complete only when every payment has a result.
   */
  void processResultFile(Path path) throws IOException {

    List<ResultRow> rows = readResults(path);

    if (rows.isEmpty()) {
      return;
    }

    String batchId = rows.getFirst().batchId();

    if (rows.stream().anyMatch(
        row -> !row.batchId().equals(batchId))) {
      throw new IllegalArgumentException(
          "A result file must contain one batch ID");
    }

    Set<String> seen = new HashSet<>();
    List<ProcessedRow> results = new ArrayList<>();

    for (ResultRow row : rows) {

      if (!seen.add(row.reference())) {
        throw new IllegalArgumentException(
            "Duplicate payment reference in result file");
      }

      BillerResponse answer = switch (row.status()) {

        case "COMPLETED" -> {
          if (row.providerReference().isBlank()) {
            throw new IllegalArgumentException(
                "COMPLETED row requires provider_reference");
          }

          yield new BillerResponse(
              BillerResult.CONFIRMED,
              row.providerReference(),
              null);
        }

        case "FAILED" -> new BillerResponse(
            BillerResult.REFUSED,
            null,
            row.reason().isBlank()
                ? "NetCo reported payment failure"
                : row.reason());

        default -> throw new IllegalArgumentException(
            "Status must be COMPLETED or FAILED");
      };

      results.add(new ProcessedRow(
          row.reference(), row.status(), answer));
    }

    transaction.executeWithoutResult(status -> {

      List<Boolean> batchRows = jdbc.query("""
          SELECT results_processed
          FROM netco_batch
          WHERE batch_id = ?
            AND file_written = true
          FOR UPDATE
          """,
          (rs, row) -> rs.getBoolean("results_processed"),
          batchId);

      if (batchRows.size() != 1) {
        throw new IllegalArgumentException(
            "Unknown or not-yet-exported NetCo batch");
      }

      if (Boolean.TRUE.equals(batchRows.getFirst())) {
        log.info("Ignoring already completed NetCo batch {}", batchId);
        return;
      }

      for (ProcessedRow result : results) {

        List<StoredResult> storedRows = jdbc.query("""
            SELECT result_received,
                   result_status,
                   result_provider_reference,
                   result_reason
            FROM netco_payment_queue
            WHERE batch_id = ?
              AND reference = ?
            FOR UPDATE
            """,
            (rs, row) -> new StoredResult(
                rs.getBoolean("result_received"),
                rs.getString("result_status"),
                rs.getString("result_provider_reference"),
                rs.getString("result_reason")),
            batchId,
            result.reference());

        if (storedRows.size() != 1) {
          throw new IllegalArgumentException(
              "Result reference does not belong to this batch: "
                  + result.reference());
        }

        StoredResult stored = storedRows.getFirst();

        String providerReference = result.answer().billerReference();
        String reason = result.answer().reason();

        if (stored.received()) {

          boolean identical =
              result.status().equals(stored.status())
                  && Objects.equals(
                      providerReference, stored.providerReference())
                  && Objects.equals(reason, stored.reason());

          if (!identical) {
            throw new IllegalArgumentException(
                "Conflicting result received for payment "
                    + result.reference());
          }

          continue;
        }

        events.publishEvent(
            new BillerResultReceived(
                result.reference(),
                result.answer()));

        int updated = jdbc.update("""
            UPDATE netco_payment_queue
            SET result_received = true,
                result_status = ?,
                result_provider_reference = ?,
                result_reason = ?,
                result_file_name = ?,
                result_received_at = now()
            WHERE batch_id = ?
              AND reference = ?
              AND result_received = false
            """,
            result.status(),
            providerReference,
            reason,
            path.getFileName().toString(),
            batchId,
            result.reference());

        if (updated != 1) {
          throw new IllegalStateException(
              "Could not persist NetCo result for "
                  + result.reference());
        }
      }

      Integer pending = jdbc.queryForObject("""
          SELECT count(*)
          FROM netco_payment_queue
          WHERE batch_id = ?
            AND result_received = false
          """, Integer.class, batchId);

      boolean complete = pending != null && pending == 0;

      jdbc.update("""
          UPDATE netco_batch
          SET results_processed = ?,
              result_file_name = ?
          WHERE batch_id = ?
          """,
          complete,
          path.getFileName().toString(),
          batchId);

      log.info(
          "Processed NetCo result file for batch {} "
              + "({} rows, complete: {})",
          batchId, rows.size(), complete);
    });
  }

  private static List<ResultRow> readResults(Path path)
      throws IOException {

    List<ResultRow> result = new ArrayList<>();

    try (BufferedReader reader = Files.newBufferedReader(
        path, StandardCharsets.UTF_8)) {

      if (!IN_HEADER.equals(reader.readLine())) {
        throw new IllegalArgumentException(
            "Invalid NetCo result CSV header");
      }

      String line;
      int lineNumber = 1;

      while ((line = reader.readLine()) != null) {

        lineNumber++;

        if (line.isBlank()) {
          continue;
        }

        String[] fields = line.split(",", -1);

        if (fields.length != 5
            || !fields[0].matches(
                "NETCO-[0-9]{4}-[0-9]{2}-[0-9]{2}-.+")
            || !fields[1].matches("[A-Za-z0-9_-]{1,50}")
            || !Set.of("COMPLETED", "FAILED").contains(fields[2])) {

          throw new IllegalArgumentException(
              "Invalid NetCo result row " + lineNumber);
        }

        result.add(new ResultRow(
            fields[0],
            fields[1],
            fields[2],
            fields[3],
            fields[4]));
      }
    }

    return List.copyOf(result);
  }

  private static void moveAtomically(
      Path source, Path target) throws IOException {

    try {
      Files.move(
          source,
          target,
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);

    } catch (AtomicMoveNotSupportedException e) {
      Files.move(
          source,
          target,
          StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private record QueueRow(
      String reference,
      String accountNumber,
      BigDecimal amount) {
  }

  private record ResultRow(
      String batchId,
      String reference,
      String status,
      String providerReference,
      String reason) {
  }

  private record ProcessedRow(
      String reference,
      String status,
      BillerResponse answer) {
  }

  private record StoredResult(
      boolean received,
      String status,
      String providerReference,
      String reason) {
  }
}
