package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Adds up the payments of one day in Cairo. */
@Service
class DailyTotalsService {

  private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

  private final PaymentRepository payments;
  private final ServiceCatalog catalog;

  DailyTotalsService(PaymentRepository payments, ServiceCatalog catalog) {
    this.payments = payments;
    this.catalog = catalog;
  }

  DailyTotals of(LocalDate date) {
    Instant start = date.atStartOfDay(CAIRO).toInstant();
    Instant nextDay = date.plusDays(1).atStartOfDay(CAIRO).toInstant();
    PaymentRepository.CompletedSums sums = payments.sumCompleted(start, nextDay);
    return new DailyTotals(date, sums.payments(), sums.total(), sums.fees(), sums.commissions(),
        failures(start, nextDay));
  }

  /** The payment only knows its service, so the catalog says which biller that is. */
  private List<DailyTotals.BillerFailures> failures(Instant start, Instant nextDay) {
    Map<UUID, Long> byBiller = new HashMap<>();
    for (PaymentRepository.ServiceFailures service : payments.countFailed(start, nextDay)) {
      // null for a disabled service, so its failures are still in the report
      UUID billerId = catalog.find(service.serviceId()).map(ServiceInfo::billerId).orElse(null);
      byBiller.merge(billerId, service.failed(), Long::sum);
    }
    return byBiller.entrySet().stream()
        .map(e -> new DailyTotals.BillerFailures(e.getKey(), e.getValue())).toList();
  }
}
