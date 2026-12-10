package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A freeze or block on a wallet. While active, the wallet cannot place holds. */
@Entity
@Table(name = "wallet_restriction")
public class WalletRestriction {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID walletId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private RestrictionReason reason;

  @Column(updatable = false)
  private String note;

  @Column(nullable = false, updatable = false)
  private Instant startsAt;

  @Column(updatable = false)
  private Instant endsAt;

  private Instant liftedAt;

  @Column(nullable = false, updatable = false)
  private String createdBy;

  /** For JPA only. */
  protected WalletRestriction() {
  }

  WalletRestriction(UUID walletId, RestrictionReason reason, String note, Instant endsAt,
      String createdBy) {
    this.id = UUID.randomUUID();
    this.walletId = walletId;
    this.reason = reason;
    this.note = note;
    this.startsAt = Instant.now();
    this.endsAt = endsAt;
    this.createdBy = createdBy;
  }

  public UUID getId() {
    return id;
  }

  public UUID getWalletId() {
    return walletId;
  }

  public RestrictionReason getReason() {
    return reason;
  }

  public String getNote() {
    return note;
  }

  public Instant getStartsAt() {
    return startsAt;
  }

  public Instant getEndsAt() {
    return endsAt;
  }

  public Instant getLiftedAt() {
    return liftedAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  void lift() {
    liftedAt = Instant.now();
  }
}
