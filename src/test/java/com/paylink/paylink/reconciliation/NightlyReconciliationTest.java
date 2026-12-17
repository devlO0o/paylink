
package com.paylink.paylink.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Tests scheduled file processing and read-only report authorization. */
@SpringBootTest(properties = "paylink.reconciliation.cron=-")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class NightlyReconciliationTest {

  private static final LocalDate DAY = LocalDate.of(2000, 2, 15);
  private static final String REPORTS = "/api/reconciliation/reports";

  @Autowired
  private DailyReconciliation daily;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private TransactionTemplate transaction;

  @Autowired
  private MockMvc mvc;

  @TempDir
  private Path directory;

  @Test
  void emptySettlementProducesOneReportAndAllowsReview() throws Exception {
    Files.writeString(directory.resolve(DAY + ".csv"),
        "reference,service_id,bill_amount,status\n");

    NightlyReconciliation scheduler = scheduler();
    scheduler.runNightly();
    scheduler.runNightly();

    assertThat(count()).isEqualTo(1);

    mvc.perform(get(REPORTS)
            .param("day", DAY.toString())
            .with(user("finance").roles("FINANCE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].matched").value(0));

    mvc.perform(get(REPORTS)
            .param("day", DAY.toString())
            .with(user("support").roles("SUPPORT")))
        .andExpect(status().isOk());

    mvc.perform(get(REPORTS)
            .param("day", DAY.toString())
            .with(user("customer").roles("CUSTOMER")))
        .andExpect(status().isForbidden());
  }

  @Test
  void missingSettlementDoesNotProduceFalseReport() {
    scheduler().runNightly();
    assertThat(count()).isZero();
  }

  private NightlyReconciliation scheduler() {
    ZoneId zone = ZoneId.of("Africa/Cairo");
    Instant now = DAY.plusDays(1).atStartOfDay(zone).toInstant();

    return new NightlyReconciliation(daily, jdbc, transaction, Clock.fixed(now, zone),
        zone.getId(), directory.toString());
  }

  private Integer count() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM reconciliation_report WHERE settlement_day = ?",
        Integer.class, DAY);
  }
}
