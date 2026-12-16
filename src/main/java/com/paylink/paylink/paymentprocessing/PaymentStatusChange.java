package com.paylink.paylink.paymentprocessing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One row of the status history. The from status is null when the payment is created. */
@Entity
@Table(name = "payment_status_history")
class PaymentStatusChange {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID paymentId;

  @Enumerated(EnumType.STRING)
  @Column(updatable = false)
  private PaymentStatus fromStatus;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaymentStatus toStatus;

  @Column(nullable = false, updatable = false)
  private String event;

  @Column(updatable = false)
  private String reason;

  @Column(nullable = false, updatable = false)
  private Instant changedAt;

  /** For JPA only. */
  protected PaymentStatusChange() {
  }

  PaymentStatusChange(UUID paymentId, PaymentStatus fromStatus, PaymentStatus toStatus,
      String event, String reason) {
    this.id = UUID.randomUUID();
    this.paymentId = paymentId;
    this.fromStatus = fromStatus;
    this.toStatus = toStatus;
    this.event = event;
    this.reason = reason;
    this.changedAt = Instant.now();
  }

  PaymentDetails.StatusChange toView() {
    return new PaymentDetails.StatusChange(fromStatus, toStatus, event, reason, changedAt);
  }
}
