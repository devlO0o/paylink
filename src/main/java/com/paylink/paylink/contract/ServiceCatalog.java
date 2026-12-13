package com.paylink.paylink.contract;

import java.util.Optional;
import java.util.UUID;

/** Finds a biller's service. Implemented by the Biller Catalog module. */
public interface ServiceCatalog {

  /** The service, or empty when there is none with this id. */
  Optional<ServiceInfo> find(UUID serviceId);
}
