package com.paylink.paylink.reconciliation;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs the previous day's reconciliation when its complete settlement file is available. */
@Component
class NightlyReconciliation {

  private static final Logger log = LoggerFactory.getLogger(NightlyReconciliation.class);
  private final DailyReconciliation daily;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final Clock clock;
  private final ZoneId zone;
  private final Path directory;

  NightlyReconciliation(DailyReconciliation daily, JdbcTemplate jdbc,
      TransactionTemplate transaction, Clock clock,
      @Value("${paylink.reconciliation.zone:Africa/Cairo}") String zone,
      @Value("${paylink.reconciliation.directory:./settlements}") String directory) {
    this.daily = daily;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.clock = clock;
    this.zone = ZoneId.of(zone);
    this.directory = Path.of(directory);
  }

  @Scheduled(cron = "${paylink.reconciliation.cron:0 0 2 * * *}",
      zone = "${paylink.reconciliation.zone:Africa/Cairo}")
  void runNightly() {
    LocalDate day = LocalDate.now(clock.withZone(zone)).minusDays(1);
    Path file = directory.resolve(day + ".csv");
    if (!Files.isRegularFile(file)) {
      log.warn("Settlement file missing for {}; no report generated", day);
      return;
    }
    try (Reader reader = Files.newBufferedReader(file)) {
      List<SettlementEntry> entries = SettlementFileReader.read(reader);
      transaction.executeWithoutResult(tx -> {
        // Serialize nightly writers, even when two application instances run at once.
        jdbc.execute("LOCK TABLE reconciliation_report IN SHARE ROW EXCLUSIVE MODE");
        Boolean exists = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM reconciliation_report WHERE settlement_day = ?)
            """, Boolean.class, day);
        if (!Boolean.TRUE.equals(exists)) {
          daily.run(day, entries);
        }
      });
    } catch (IOException | RuntimeException e) {
      log.error("Reconciliation failed for {}", day, e);
    }
  }
}
