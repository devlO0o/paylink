package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.UUID;

/** Published when the biller confirmed a payment. Listen with a plain EventListener. */
public record PaymentCompleted(UUID paymentId, UUID customerId, UUID serviceId, String reference,
    BigDecimal billAmount, BigDecimal totalAmount) {
}
