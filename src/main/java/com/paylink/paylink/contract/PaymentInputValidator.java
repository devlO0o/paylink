package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** Validates biller input fields and bill amounts before a payment or inquiry. */
public interface PaymentInputValidator {

  /** Validates the service and customer fields; throws a WalletException when invalid. */
  void validateInputs(UUID serviceId, Map<String, String> inputValues);

  /** Validates the service, customer fields and amount; throws when invalid. */
  void validate(UUID serviceId, Map<String, String> inputValues, BigDecimal amount);
}
