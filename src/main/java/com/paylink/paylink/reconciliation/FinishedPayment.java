package com.paylink.paylink.reconciliation;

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

/** A finished payment, to compare with the biller's settlement file. */
@Entity
@Table(name = "reconciliation_payment")
class FinishedPayment {

  @Id
  private UUID paymentId;

  @Column(nullable = false, updatable = false)
  private String reference;

  @Column(nullable = false, updatable = false)
  private UUID serviceId;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal billAmount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaymentEventType status;

  @Column(nullable = false, updatable = false)
  private Instant finishedAt;

  /** For JPA only. */
  protected FinishedPayment() {
  }

  FinishedPayment(PaymentEvent event) {
    this.paymentId = event.paymentId();
    this.reference = event.reference();
    this.serviceId = event.serviceId();
    this.billAmount = event.billAmount();
    this.status = event.type();
    this.finishedAt = event.occurredAt();
  }
}
