package com.paylink.paylink.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Read-only access to reconciliation reports and their support review flags. */
@RestController
@RequestMapping("/api/reconciliation/reports")
class ReconciliationReportController {

  private final JdbcTemplate jdbc;

  ReconciliationReportController(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @GetMapping
  List<Map<String, Object>> reports(@RequestParam LocalDate day, Authentication auth) {
    requireReviewer(auth);
    return jdbc.queryForList("""
        SELECT id, settlement_day, created_at, matched, paylink_count, biller_count
        FROM reconciliation_report WHERE settlement_day = ? ORDER BY created_at DESC
        """, day);
  }

  @GetMapping("/{id}/discrepancies")
  List<Map<String, Object>> discrepancies(@PathVariable UUID id, Authentication auth) {
    requireReviewer(auth);
    Boolean exists = jdbc.queryForObject("""
        SELECT EXISTS (SELECT 1 FROM reconciliation_report WHERE id = ?)
        """, Boolean.class, id);
    if (!Boolean.TRUE.equals(exists)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "report not found");
    }
    return jdbc.queryForList("""
        SELECT id, reference, kind, priority, review_status,
          paylink_service_id, paylink_amount, paylink_status,
          biller_service_id, biller_amount, biller_status
        FROM reconciliation_discrepancy WHERE report_id = ? ORDER BY reference, kind
        """, id);
  }

  private static void requireReviewer(Authentication auth) {
    if (auth == null || !auth.isAuthenticated() || auth.getAuthorities().stream().noneMatch(
        authority -> List.of("ROLE_ADMIN", "ROLE_FINANCE", "ROLE_SUPPORT")
            .contains(authority.getAuthority()))) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "review role required");
    }
  }
}
