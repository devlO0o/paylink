package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A wallet with stored available and held balances. Only {@link WalletService} changes them, and
 * always in the same transaction as the matching ledger entry (AC-08-B).
 */
@Entity
@Table(name = "wallet")
public class Wallet {

  @Id
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private WalletType walletType;

  @Column(updatable = false)
  private UUID ownerId;

  @Column(updatable = false)
  private String systemCode;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal availableBalance;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal heldBalance;

  @Version
  private long version;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA only. */
  protected Wallet() {
  }

  /** Creates an empty wallet for a customer or an agent. */
  Wallet(WalletType walletType, UUID ownerId) {
    this.id = UUID.randomUUID();
    this.walletType = walletType;
    this.ownerId = ownerId;
    this.availableBalance = BigDecimal.ZERO;
    this.heldBalance = BigDecimal.ZERO;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public WalletType getWalletType() {
    return walletType;
  }

  public UUID getOwnerId() {
    return ownerId;
  }

  public String getSystemCode() {
    return systemCode;
  }

  public BigDecimal getAvailableBalance() {
    return availableBalance;
  }

  public BigDecimal getHeldBalance() {
    return heldBalance;
  }

  void addAvailable(BigDecimal amount) {
    availableBalance = availableBalance.add(amount);
  }

  void moveAvailableToHeld(BigDecimal amount) {
    availableBalance = availableBalance.subtract(amount);
    heldBalance = heldBalance.add(amount);
  }

  void moveHeldToAvailable(BigDecimal amount) {
    heldBalance = heldBalance.subtract(amount);
    availableBalance = availableBalance.add(amount);
  }

  void removeHeld(BigDecimal amount) {
    heldBalance = heldBalance.subtract(amount);
  }
}
