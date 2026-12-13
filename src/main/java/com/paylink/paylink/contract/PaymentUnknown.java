package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Published when the biller did not answer in time and the money stays held. Listen with a plain
 * EventListener.
 */
public record PaymentUnknown(UUID paymentId, UUID customerId, UUID serviceId, String reference,
    BigDecimal billAmount, BigDecimal totalAmount) {
}
