package com.paylink.paylink.billercatalog;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.Money;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.PaymentInputValidator;
import com.paylink.paylink.contract.ServiceCatalog;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates customer input and bill amounts against the active Biller Catalog. */
@Service
class CatalogInputValidator implements PaymentInputValidator {

  private final ServiceCatalog catalog;
  private final BillerServiceRepository services;
  private final ServiceInputFieldRepository fields;

  CatalogInputValidator(
      ServiceCatalog catalog,
      BillerServiceRepository services,
      ServiceInputFieldRepository fields) {
    this.catalog = catalog;
    this.services = services;
    this.fields = fields;
  }

  @Override
  @Transactional(readOnly = true)
  public void validateInputs(UUID serviceId, Map<String, String> inputValues) {
    BillerService service = activeService(serviceId);
    validateFields(service.getId(), inputValues);
  }

  @Override
  @Transactional(readOnly = true)
  public void validate(
      UUID serviceId, Map<String, String> inputValues, BigDecimal amount) {
    BillerService service = activeService(serviceId);
    validateFields(service.getId(), inputValues);

    if (!Money.isValid(amount)
        || amount.compareTo(service.getMinAmount()) < 0
        || amount.compareTo(service.getMaxAmount()) > 0) {
      throw new WalletException(
          ErrorCode.INVALID_AMOUNT,
          "amount must be between " + service.getMinAmount() + " and "
              + service.getMaxAmount());
    }
  }

  private BillerService activeService(UUID serviceId) {
    if (serviceId == null || catalog.find(serviceId).isEmpty()) {
      throw new WalletException(ErrorCode.SERVICE_NOT_FOUND, "service not found");
    }
    return services.findById(serviceId)
        .orElseThrow(() -> new WalletException(
            ErrorCode.SERVICE_NOT_FOUND, "service not found"));
  }

  private void validateFields(UUID serviceId, Map<String, String> inputValues) {
    Map<String, String> supplied = inputValues == null ? Map.of() : inputValues;
    List<ServiceInputField> required =
        fields.findByServiceIdOrderBySortOrder(serviceId);
    Set<String> expectedKeys = new HashSet<>();

    for (ServiceInputField field : required) {
      expectedKeys.add(field.getFieldKey());
      String value = supplied.get(field.getFieldKey());
      if (value == null || !Pattern.matches(field.getValidationRegex(), value)) {
        throw new WalletException(
            ErrorCode.INVALID_INPUT, field.getLabel() + " is missing or invalid");
      }
    }

    for (String key : supplied.keySet()) {
      if (!expectedKeys.contains(key)) {
        throw new WalletException(
            ErrorCode.INVALID_INPUT, "unexpected input field: " + key);
      }
    }
  }
}
