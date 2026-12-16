package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** The body of a pay request. Only an agent sends the customer id. */
public record PayBillRequest(UUID customerId, UUID serviceId, Map<String, String> inputValues,
    BigDecimal amount, String pin) {

  /** A record prints all its fields, so this hides the PIN from the log. */
  @Override
  public String toString() {
    return "PayBillRequest[customerId=" + customerId + ", serviceId=" + serviceId
        + ", inputValues=" + inputValues + ", amount=" + amount + ", pin=***]";
  }
}
