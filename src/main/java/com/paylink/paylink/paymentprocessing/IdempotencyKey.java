package com.paylink.paylink.paymentprocessing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A key sent with a payment request. The database allows it once in each wallet. */
@Entity
@Table(name = "idempotency_key")
class IdempotencyKey {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID walletId;

  @Column(nullable = false, updatable = false)
  private String idempotencyKey;

  @Column(nullable = false, updatable = false)
  private UUID paymentId;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA only. */
  protected IdempotencyKey() {
  }

  IdempotencyKey(UUID walletId, String idempotencyKey, UUID paymentId) {
    this.id = UUID.randomUUID();
    this.walletId = walletId;
    this.idempotencyKey = idempotencyKey;
    this.paymentId = paymentId;
    this.createdAt = Instant.now();
  }

  UUID getPaymentId() {
    return paymentId;
  }
}
