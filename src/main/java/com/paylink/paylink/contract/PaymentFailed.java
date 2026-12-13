package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.UUID;

/** Published when the biller refused and the money is back. Listen with a plain EventListener. */
public record PaymentFailed(UUID paymentId, UUID customerId, UUID serviceId, String reference,
    BigDecimal billAmount, BigDecimal totalAmount, String reason) {
}
