package com.paylink.paylink.billercatalog;

import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers the fees and the payment core from the catalog tables. A disabled service or a service
 * of a disabled biller is "not found", so nobody can start a new payment for it (AC-29-E).
 */
@Service
class DatabaseServiceCatalog implements ServiceCatalog {

  private final BillerServiceRepository services;
  private final BillerRepository billers;

  DatabaseServiceCatalog(BillerServiceRepository services, BillerRepository billers) {
    this.services = services;
    this.billers = billers;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<ServiceInfo> find(UUID serviceId) {
    return services.findById(serviceId)
        .filter(BillerService::isActive)
        .flatMap(service -> billers.findById(service.getBillerId())
            .filter(Biller::isActive)
            .map(biller -> new ServiceInfo(service.getCategory(), biller.getId())));
  }
}
