package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A PayLink customer. Every customer owns exactly one CUSTOMER wallet. */
@Entity
@Table(name = "customer")
public class Customer {

  @Id
  private UUID id;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false, unique = true)
  private String phone;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private VerificationLevel level;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  private String pinHash;

  /** For JPA only. */
  protected Customer() {
  }

  /** Creates a customer at the BASIC level (AC-01-B). */
  public Customer(String name, String phone) {
    this.id = UUID.randomUUID();
    this.name = name;
    this.phone = phone;
    this.level = VerificationLevel.BASIC;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public String getPhone() {
    return phone;
  }

  public VerificationLevel getLevel() {
    return level;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  /** True once the customer has set a payment PIN (FR-02). */
  public boolean hasPin() {
    return pinHash != null;
  }

  void setPinHash(String pinHash) {
    this.pinHash = pinHash;
  }

  /** Raises the customer to VERIFIED (after an admin approves, AC-02-C). */
  public void upgradeToVerified() {
    level = VerificationLevel.VERIFIED;
  }
}
