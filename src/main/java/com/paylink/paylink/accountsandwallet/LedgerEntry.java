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

/** One immutable money movement. Amounts are positive; the type says the direction. */
@Entity
@Table(name = "ledger_entry")
public class LedgerEntry {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID walletId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private EntryType type;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(updatable = false)
  private UUID paymentId;

  @Column(updatable = false)
  private String reason;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA only. */
  protected LedgerEntry() {
  }

  LedgerEntry(UUID walletId, EntryType type, BigDecimal amount, UUID paymentId, String reason) {
    this.id = UUID.randomUUID();
    this.walletId = walletId;
    this.type = type;
    this.amount = amount;
    this.paymentId = paymentId;
    this.reason = reason;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getWalletId() {
    return walletId;
  }

  public EntryType getType() {
    return type;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public UUID getPaymentId() {
    return paymentId;
  }

  public String getReason() {
    return reason;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
