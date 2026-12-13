package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Cash an agent received for a customer's wallet. It is credited when the agent confirms. */
@Entity
@Table(name = "cash_deposit")
class CashDeposit {

  @Id
  private String reference;

  @Column(nullable = false, updatable = false)
  private UUID agentId;

  @Column(nullable = false, updatable = false)
  private UUID walletId;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private DepositStatus status;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  private Instant closedAt;

  /** For JPA only. */
  protected CashDeposit() {
  }

  CashDeposit(UUID agentId, UUID walletId, BigDecimal amount) {
    this.reference = "D-" + UUID.randomUUID();
    this.agentId = agentId;
    this.walletId = walletId;
    this.amount = amount;
    this.status = DepositStatus.PENDING;
    this.createdAt = Instant.now();
  }

  String getReference() {
    return reference;
  }

  UUID getAgentId() {
    return agentId;
  }

  UUID getWalletId() {
    return walletId;
  }

  BigDecimal getAmount() {
    return amount;
  }

  DepositStatus getStatus() {
    return status;
  }

  Instant getCreatedAt() {
    return createdAt;
  }

  void close(DepositStatus result) {
    status = result;
    closedAt = Instant.now();
  }
}
