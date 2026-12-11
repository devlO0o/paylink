package com.paylink.paylink.notifications;

import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes audit records (AC-08-C, NFR-09). Every module calls this for money movements and admin
 * actions. It joins the caller's transaction, so a money movement and its record commit together.
 */
@Service
public class AuditLog {

  /** Actor used until login exists (Day 2). */
  public static final String SYSTEM = "SYSTEM";

  private final AuditRecordRepository records;

  AuditLog(AuditRecordRepository records) {
    this.records = records;
  }

  /** Records one action. {@code amount} is null when no money is involved. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void record(String actor, String action, String entityType, String entityId,
      String reason, BigDecimal amount, String outcome) {
    records.save(new AuditRecord(actor, action, entityType, entityId, reason, amount, outcome));
  }
}
