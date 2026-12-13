package com.paylink.paylink.messaging;

import com.paylink.paylink.contract.PaymentEvent;
import com.paylink.paylink.contract.PaymentEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A payment event that waits for RabbitMQ, or was already published. */
@Entity
@Table(name = "payment_event_outbox")
class OutboxEvent {

  @Id
  private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaymentEventType type;

  @Column(nullable = false, updatable = false)
  private UUID paymentId;

  @Column(nullable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, updatable = false)
  private UUID serviceId;

  @Column(nullable = false, updatable = false)
  private String reference;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal billAmount;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal totalAmount;

  @Column(updatable = false)
  private String reason;

  @Column(nullable = false, updatable = false)
  private Instant occurredAt;

  private Instant publishedAt;

  /** For JPA only. */
  protected OutboxEvent() {
  }

  OutboxEvent(PaymentEvent event) {
    this.id = UUID.randomUUID();
    this.type = event.type();
    this.paymentId = event.paymentId();
    this.customerId = event.customerId();
    this.serviceId = event.serviceId();
    this.reference = event.reference();
    this.billAmount = event.billAmount();
    this.totalAmount = event.totalAmount();
    this.reason = event.reason();
    this.occurredAt = event.occurredAt();
  }

  PaymentEvent toEvent() {
    return new PaymentEvent(type, paymentId, customerId, serviceId, reference, billAmount,
        totalAmount, reason, occurredAt);
  }

  void published(Instant now) {
    publishedAt = now;
  }
}
