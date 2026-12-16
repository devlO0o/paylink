
package com.paylink.paylink.billercatalog;

import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class DatabaseServiceCatalog implements ServiceCatalog {

  private final BillerServiceRepository services;
  private final BillerRepository billers;
  private final ServiceInputFieldRepository fields;

  DatabaseServiceCatalog(
      BillerServiceRepository services,
      BillerRepository billers,
      ServiceInputFieldRepository fields) {
    this.services = services;
    this.billers = billers;
    this.fields = fields;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<ServiceInfo> find(UUID serviceId) {
    return activeService(serviceId)
        .flatMap(service -> billers.findById(service.getBillerId())
            .filter(Biller::isActive)
            .map(biller -> new ServiceInfo(
                service.getCategory(), biller.getId())));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<String> validateInputValues(
      UUID serviceId, Map<String, String> inputValues) {

    Optional<BillerService> found = activeService(serviceId);
    if (found.isEmpty()) {
      return Optional.empty();
    }

    Map<String, String> supplied =
        inputValues == null ? Map.of() : inputValues;

    List<ServiceInputField> required =
        fields.findByServiceIdOrderBySortOrder(serviceId);

    Set<String> expectedKeys = new HashSet<>();

    for (ServiceInputField field : required) {
      expectedKeys.add(field.getFieldKey());

      String value = supplied.get(field.getFieldKey());

      if (value == null
          || !Pattern.matches(field.getValidationRegex(), value)) {
        return Optional.of(
            field.getLabel() + " is missing or invalid");
      }
    }

    for (String key : supplied.keySet()) {
      if (!expectedKeys.contains(key)) {
        return Optional.of("unexpected input field: " + key);
      }
    }

    return Optional.empty();
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<String> validateAmount(
      UUID serviceId, BigDecimal amount) {

    Optional<BillerService> found = activeService(serviceId);

    if (found.isEmpty()) {
      return Optional.empty();
    }

    BillerService service = found.get();

    if (amount == null
        || amount.compareTo(service.getMinAmount()) < 0
        || amount.compareTo(service.getMaxAmount()) > 0) {
      return Optional.of(
          "amount must be between "
              + service.getMinAmount()
              + " and "
              + service.getMaxAmount());
    }

    return Optional.empty();
  }

  @Override
  @Transactional(readOnly = true)
  public boolean supportsInquiry(UUID serviceId) {
    return activeService(serviceId)
        .map(BillerService::isSupportsInquiry)
        .orElse(false);
  }

  private Optional<BillerService> activeService(UUID serviceId) {
    return services.findById(serviceId)
        .filter(BillerService::isActive)
        .filter(service -> billers.findById(service.getBillerId())
            .map(Biller::isActive)
            .orElse(false));
  }
}
