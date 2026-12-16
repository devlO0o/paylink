
package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Finds a biller's service. Implemented by the Biller Catalog module. */
public interface ServiceCatalog {

  /** The service, or empty when there is none with this id. */
  Optional<ServiceInfo> find(UUID serviceId);

  /** Validates the customer input fields for a service. */
  default Optional<String> validateInputValues(
      UUID serviceId, Map<String, String> inputValues) {
    return Optional.empty();
  }

  /** Validates the bill amount against the service limits. */
  default Optional<String> validateAmount(
      UUID serviceId, BigDecimal amount) {
    return Optional.empty();
  }

  /** Checks whether the service supports bill inquiry. */
  default boolean supportsInquiry(UUID serviceId) {
    return true;
  }
}
