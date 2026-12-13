package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** The body of a pay request. The agent is null when the customer pays from the app. */
public record PayBillRequest(UUID customerId, UUID agentId, UUID serviceId,
    Map<String, String> inputValues, BigDecimal amount) {
}
