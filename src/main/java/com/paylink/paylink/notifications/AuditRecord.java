package com.paylink.paylink.notifications;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One immutable audit record (AC-08-C): who, what, on which record, why, amount, outcome, when. */
@Entity
@Table(name = "audit_log")
public class AuditRecord {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private String actor;

  @Column(nullable = false, updatable = false)
  private String action;

  @Column(nullable = false, updatable = false)
  private String entityType;

  @Column(nullable = false, updatable = false)
  private String entityId;

  @Column(updatable = false)
  private String reason;

  @Column(updatable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(nullable = false, updatable = false)
  private String outcome;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA only. */
  protected AuditRecord() {
  }

  AuditRecord(String actor, String action, String entityType, String entityId, String reason,
      BigDecimal amount, String outcome) {
    this.id = UUID.randomUUID();
    this.actor = actor;
    this.action = action;
    this.entityType = entityType;
    this.entityId = entityId;
    this.reason = reason;
    this.amount = amount;
    this.outcome = outcome;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public String getActor() {
    return actor;
  }

  public String getAction() {
    return action;
  }

  public String getEntityType() {
    return entityType;
  }

  public String getEntityId() {
    return entityId;
  }

  public String getReason() {
    return reason;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public String getOutcome() {
    return outcome;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
