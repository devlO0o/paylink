package com.paylink.paylink.feesandcommissions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Makes the services of one biller free between two dates. */
@Entity
@Table(name = "promotion")
class Promotion {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID billerId;

  @Column(nullable = false, updatable = false)
  private Instant startsAt;

  @Column(nullable = false)
  private Instant endsAt;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  /** For JPA only. */
  protected Promotion() {
  }

  Promotion(UUID billerId, Instant startsAt, Instant endsAt, Instant createdAt) {
    this.id = UUID.randomUUID();
    this.billerId = billerId;
    this.startsAt = startsAt;
    this.endsAt = endsAt;
    this.createdAt = createdAt;
  }

  UUID getId() {
    return id;
  }

  UUID getBillerId() {
    return billerId;
  }

  Instant getStartsAt() {
    return startsAt;
  }

  Instant getEndsAt() {
    return endsAt;
  }

  /** Ends it now; one that has not started yet gets an empty window, so it never runs. */
  void end(Instant now) {
    endsAt = now.isBefore(startsAt) ? startsAt : now;
  }
}
