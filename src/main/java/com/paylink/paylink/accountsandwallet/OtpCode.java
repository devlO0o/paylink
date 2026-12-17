package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A one-time code sent by SMS; only its hash is stored. */
@Entity
@Table(name = "otp_code")
class OtpCode {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private String phone;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private OtpPurpose purpose;

  @Column(nullable = false, updatable = false)
  private String codeHash;

  @Column(nullable = false, updatable = false)
  private Instant expiresAt;

  @Column(nullable = false)
  private int attempts;

  private Instant usedAt;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  protected OtpCode() {
  }

  OtpCode(String phone, OtpPurpose purpose, String codeHash, Instant expiresAt) {
    this.id = UUID.randomUUID();
    this.phone = phone;
    this.purpose = purpose;
    this.codeHash = codeHash;
    this.expiresAt = expiresAt;
    this.createdAt = Instant.now();
  }

  UUID getId() {
    return id;
  }

  String getCodeHash() {
    return codeHash;
  }

  boolean isUsable(Instant now, int maxAttempts) {
    return usedAt == null && attempts < maxAttempts && now.isBefore(expiresAt);
  }

  void failedAttempt() {
    attempts++;
  }

  void markUsed() {
    usedAt = Instant.now();
  }
}
