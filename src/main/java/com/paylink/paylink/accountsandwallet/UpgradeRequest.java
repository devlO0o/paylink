package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A customer's request to become VERIFIED, decided by an Admin (AC-02-C). */
@Entity
@Table(name = "upgrade_request")
class UpgradeRequest {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, updatable = false)
  private String nationalId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private UpgradeStatus status;

  private String decidedBy;

  private String decisionReason;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  private Instant decidedAt;

  protected UpgradeRequest() {
  }

  UpgradeRequest(UUID customerId, String nationalId) {
    this.id = UUID.randomUUID();
    this.customerId = customerId;
    this.nationalId = nationalId;
    this.status = UpgradeStatus.PENDING;
    this.createdAt = Instant.now();
  }

  void decide(UpgradeStatus decision, String actor, String reason) {
    this.status = decision;
    this.decidedBy = actor;
    this.decisionReason = reason;
    this.decidedAt = Instant.now();
  }

  UUID getId() {
    return id;
  }

  UUID getCustomerId() {
    return customerId;
  }

  String getNationalId() {
    return nationalId;
  }

  UpgradeStatus getStatus() {
    return status;
  }

  String getDecidedBy() {
    return decidedBy;
  }

  String getDecisionReason() {
    return decisionReason;
  }

  Instant getCreatedAt() {
    return createdAt;
  }

  Instant getDecidedAt() {
    return decidedAt;
  }
}
