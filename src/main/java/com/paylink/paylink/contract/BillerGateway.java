package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Sends a payment to the biller of the service and waits at most 10 seconds. */
public interface BillerGateway {

  /** The amount is the bill without PayLink's fee. */
  BillerResponse pay(UUID serviceId, String reference, Map<String, String> inputValues,
      BigDecimal amount);
}
