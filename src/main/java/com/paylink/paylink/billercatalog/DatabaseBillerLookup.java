package com.paylink.paylink.billercatalog;

import com.paylink.paylink.contract.BillerLookup;
import com.paylink.paylink.contract.BillerRoute;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Answers the biller integration from the catalog tables. */
@Service
class DatabaseBillerLookup implements BillerLookup {

  private final BillerServiceRepository services;
  private final BillerRepository billers;

  DatabaseBillerLookup(BillerServiceRepository services, BillerRepository billers) {
    this.services = services;
    this.billers = billers;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<BillerRoute> find(UUID serviceId) {
    return services.findById(serviceId)
        .flatMap(service -> billers.findById(service.getBillerId())
            .map(biller -> new BillerRoute(
                biller.getAdapterKey(),
                service.isActive() && biller.isActive(),
                service.isSupportsInquiry())));
  }
}
