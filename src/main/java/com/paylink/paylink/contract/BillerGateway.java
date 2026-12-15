package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Talks to the biller of a service; every call waits at most 10 seconds. */
public interface BillerGateway {

  /** The amount is the bill without PayLink's fee. */
  BillerResponse pay(UUID serviceId, String reference, Map<String, String> inputValues,
      BigDecimal amount);

  /**
   * Asks the biller what the customer owes (FR-12). Empty means the biller does not know this
   * bill. Services without an inquiry, like TopUpNet, are not asked.
   */
  default Optional<BillInquiry> inquire(UUID serviceId, Map<String, String> inputValues) {
    throw new UnsupportedOperationException("inquire is not implemented");
  }

  /**
   * Asks the biller again about a payment that was sent before, with the same reference. When the
   * biller gives no clear answer the result is TIMEOUT, never REFUSED.
   */
  default BillerResponse query(UUID serviceId, String reference) {
    throw new UnsupportedOperationException("query is not implemented");
  }
}
