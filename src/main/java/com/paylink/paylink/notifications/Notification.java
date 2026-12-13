package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One message to a customer about a payment, and how its delivery is going. */
@Entity
@Table(name = "notification")
class Notification {

  private static final int MAX_ERROR = 500;

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID paymentId;

  @Column(nullable = false, updatable = false)
  private UUID customerId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaymentEventType eventType;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private Channel channel;

  @Column(nullable = false, updatable = false)
  private String recipient;

  @Column(nullable = false, updatable = false)
  private String body;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private DeliveryStatus status;

  @Column(nullable = false)
  private int attempts;

  private Instant nextAttemptAt;

  private String lastError;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  private Instant sentAt;

  /** For JPA only. */
  protected Notification() {
  }

  Notification(UUID paymentId, UUID customerId, PaymentEventType eventType, Channel channel,
      String recipient, String body, Instant now) {
    this.id = UUID.randomUUID();
    this.paymentId = paymentId;
    this.customerId = customerId;
    this.eventType = eventType;
    this.channel = channel;
    this.recipient = recipient;
    this.body = body;
    this.status = DeliveryStatus.PENDING;
    this.nextAttemptAt = now;
    this.createdAt = now;
  }

  void sent(Instant now) {
    attempts++;
    status = DeliveryStatus.SENT;
    sentAt = now;
    nextAttemptAt = null;
  }

  /** Plans the next try, or gives up when every retry was used. */
  void failed(String error, List<Duration> retryAfter) {
    attempts++;
    lastError = error == null || error.length() <= MAX_ERROR
        ? error : error.substring(0, MAX_ERROR);
    if (attempts > retryAfter.size()) {
      status = DeliveryStatus.UNDELIVERED;
      nextAttemptAt = null;
    } else {
      nextAttemptAt = createdAt.plus(retryAfter.get(attempts - 1));
    }
  }

  UUID getId() {
    return id;
  }

  UUID getPaymentId() {
    return paymentId;
  }

  PaymentEventType getEventType() {
    return eventType;
  }

  Channel getChannel() {
    return channel;
  }

  String getRecipient() {
    return recipient;
  }

  String getBody() {
    return body;
  }

  DeliveryStatus getStatus() {
    return status;
  }

  int getAttempts() {
    return attempts;
  }

  Instant getNextAttemptAt() {
    return nextAttemptAt;
  }

  String getLastError() {
    return lastError;
  }

  Instant getCreatedAt() {
    return createdAt;
  }

  Instant getSentAt() {
    return sentAt;
  }
}
