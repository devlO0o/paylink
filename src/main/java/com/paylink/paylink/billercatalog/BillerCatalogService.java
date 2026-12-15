package com.paylink.paylink.billercatalog;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.Money;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.billercatalog.CatalogDtos.BillerChange;
import com.paylink.paylink.billercatalog.CatalogDtos.BillerRequest;
import com.paylink.paylink.billercatalog.CatalogDtos.BillerView;
import com.paylink.paylink.billercatalog.CatalogDtos.FieldRequest;
import com.paylink.paylink.billercatalog.CatalogDtos.FieldView;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceChange;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceRequest;
import com.paylink.paylink.billercatalog.CatalogDtos.ServiceView;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shows the catalog and lets an admin add, edit and disable billers and services. */
@Service
class BillerCatalogService {

  private static final Pattern CODE = Pattern.compile("[A-Z0-9_]{2,30}");
  private static final Pattern FIELD_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9]{0,29}");
  private static final int MAX_FIELDS = 10;

  private final BillerRepository billers;
  private final BillerServiceRepository services;
  private final ServiceInputFieldRepository fields;
  private final AuditLog audit;
  private final Clock clock;

  BillerCatalogService(BillerRepository billers, BillerServiceRepository services,
      ServiceInputFieldRepository fields, AuditLog audit, Clock clock) {
    this.billers = billers;
    this.services = services;
    this.fields = fields;
    this.audit = audit;
    this.clock = clock;
  }

  /** The billers with their services; customers only see what is active. */
  @Transactional(readOnly = true)
  List<BillerView> list(boolean onlyActive) {
    return billers.findAllByOrderByName().stream()
        .filter(biller -> !onlyActive || biller.isActive())
        .map(biller -> view(biller, onlyActive))
        .toList();
  }

  @Transactional
  BillerView addBiller(BillerRequest request) {
    if (request == null || !isCode(request.code()) || !isCode(request.adapterKey())
        || !isName(request.name())) {
      throw new WalletException(ErrorCode.INVALID_BILLER, "send a code and an adapterKey with"
          + " 2 to 30 capital letters, digits or _, and a name of up to 100 characters");
    }
    if (billers.existsByCode(request.code())) {
      throw new WalletException(ErrorCode.BILLER_CODE_EXISTS, "this biller code is used");
    }
    Biller biller = billers.save(new Biller(request.code(), request.name().strip(),
        request.adapterKey(), clock.instant()));
    writeAudit("ADD_BILLER", "BILLER", biller.getId(), "code " + biller.getCode());
    return view(biller, false);
  }

  @Transactional
  BillerView renameBiller(UUID id, BillerChange change) {
    Biller biller = findBiller(id);
    if (change == null || !isName(change.name())) {
      throw new WalletException(ErrorCode.INVALID_BILLER, "send a name of up to 100 characters");
    }
    String reason = biller.getName() + " -> " + change.name().strip();
    biller.rename(change.name().strip(), clock.instant());
    writeAudit("EDIT_BILLER", "BILLER", id, reason);
    return view(biller, false);
  }

  @Transactional
  BillerView setBillerActive(UUID id, boolean active) {
    Biller biller = findBiller(id);
    biller.setActive(active, clock.instant());
    writeAudit(active ? "ENABLE_BILLER" : "DISABLE_BILLER", "BILLER", id,
        "code " + biller.getCode());
    return view(biller, false);
  }

  @Transactional
  ServiceView addService(UUID billerId, ServiceRequest request) {
    findBiller(billerId);
    if (request == null || !isCode(request.code()) || !isName(request.name())
        || request.category() == null || !areAmountsValid(request.minAmount(),
        request.maxAmount())) {
      throw new WalletException(ErrorCode.INVALID_SERVICE, "send a code, a name, a category and"
          + " amounts above 0 with at most 2 decimals, minimum up to maximum");
    }
    List<FieldRequest> wanted = request.fields() == null ? List.of() : request.fields();
    checkFields(wanted);
    if (services.existsByBillerIdAndCode(billerId, request.code())) {
      throw new WalletException(ErrorCode.SERVICE_CODE_EXISTS,
          "this biller already has a service with this code");
    }
    BillerService service = services.save(new BillerService(billerId, request.code(),
        request.name().strip(), request.category(), request.minAmount(), request.maxAmount(),
        request.supportsInquiry()));
    int order = 1;
    for (FieldRequest field : wanted) {
      fields.save(new ServiceInputField(service.getId(), field.key(), field.label().strip(),
          field.regex(), order++));
    }
    writeAudit("ADD_SERVICE", "BILLER_SERVICE", service.getId(), "code " + service.getCode());
    return view(service);
  }

  @Transactional
  ServiceView changeService(UUID serviceId, ServiceChange change) {
    BillerService service = findService(serviceId);
    if (change == null || !isName(change.name())
        || !areAmountsValid(change.minAmount(), change.maxAmount())) {
      throw new WalletException(ErrorCode.INVALID_SERVICE, "send a name and amounts above 0 with"
          + " at most 2 decimals, minimum up to maximum");
    }
    String reason = service.getName() + " " + service.getMinAmount() + "-"
        + service.getMaxAmount() + " -> " + change.name().strip() + " " + change.minAmount()
        + "-" + change.maxAmount();
    service.change(change.name().strip(), change.minAmount(), change.maxAmount());
    writeAudit("EDIT_SERVICE", "BILLER_SERVICE", serviceId, reason);
    return view(service);
  }

  @Transactional
  ServiceView setServiceActive(UUID serviceId, boolean active) {
    BillerService service = findService(serviceId);
    service.setActive(active);
    writeAudit(active ? "ENABLE_SERVICE" : "DISABLE_SERVICE", "BILLER_SERVICE", serviceId,
        "code " + service.getCode());
    return view(service);
  }

  private Biller findBiller(UUID id) {
    return billers.findById(id).orElseThrow(
        () -> new WalletException(ErrorCode.BILLER_NOT_FOUND, "biller not found"));
  }

  private BillerService findService(UUID id) {
    return services.findById(id).orElseThrow(
        () -> new WalletException(ErrorCode.SERVICE_NOT_FOUND, "service not found"));
  }

  private void writeAudit(String action, String entityType, UUID id, String reason) {
    audit.record(Actors.current(), action, entityType, id.toString(), reason, null, "SUCCESS");
  }

  private BillerView view(Biller biller, boolean onlyActive) {
    List<ServiceView> offered = services.findByBillerIdOrderByName(biller.getId()).stream()
        .filter(service -> !onlyActive || service.isActive())
        .map(this::view)
        .toList();
    return new BillerView(biller.getId(), biller.getCode(), biller.getName(),
        biller.getAdapterKey(), biller.isActive(), offered);
  }

  private ServiceView view(BillerService service) {
    List<FieldView> inputs = fields.findByServiceIdOrderBySortOrder(service.getId()).stream()
        .map(field -> new FieldView(field.getFieldKey(), field.getLabel(),
            field.getValidationRegex()))
        .toList();
    return new ServiceView(service.getId(), service.getCode(), service.getName(),
        service.getCategory(), service.getMinAmount(), service.getMaxAmount(),
        service.isSupportsInquiry(), service.isActive(), inputs);
  }

  private static void checkFields(List<FieldRequest> wanted) {
    Set<String> keys = new HashSet<>();
    boolean valid = wanted.size() <= MAX_FIELDS;
    for (FieldRequest field : wanted) {
      valid = valid && field != null && field.key() != null
          && FIELD_KEY.matcher(field.key()).matches() && keys.add(field.key())
          && isName(field.label()) && isPattern(field.regex());
    }
    if (!valid) {
      throw new WalletException(ErrorCode.INVALID_SERVICE, "each field needs its own key with"
          + " letters and digits, a label and a valid regex; at most 10 fields");
    }
  }

  private static boolean isPattern(String regex) {
    if (regex == null || regex.isBlank() || regex.length() > 200) {
      return false;
    }
    try {
      Pattern.compile(regex);
      return true;
    } catch (PatternSyntaxException e) {
      return false;
    }
  }

  private static boolean isCode(String value) {
    return value != null && CODE.matcher(value).matches();
  }

  private static boolean isName(String value) {
    return value != null && !value.isBlank() && value.strip().length() <= 100;
  }

  private static boolean areAmountsValid(BigDecimal min, BigDecimal max) {
    return Money.isValid(min) && Money.isValid(max) && min.signum() > 0
        && min.compareTo(max) <= 0;
  }
}
