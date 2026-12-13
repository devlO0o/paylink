package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment event as it travels through RabbitMQ, as JSON. It can arrive twice, so a receiver
 * must ignore one it already has. The reason is only for a failed payment.
 */
public record PaymentEvent(PaymentEventType type, UUID paymentId, UUID customerId, UUID serviceId,
    String reference, BigDecimal billAmount, BigDecimal totalAmount, String reason,
    Instant occurredAt) {

  /** The exchange that copies every event to the queue of each receiver. */
  public static final String EXCHANGE = "payment-events";

  /** Where a message goes after it failed on every try, so a person can look at it. */
  public static final String DEAD_LETTERS = "dead-letters";
}
