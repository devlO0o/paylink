package com.paylink.paylink.billercatalog;

import com.paylink.paylink.contract.BillerCategory;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** The bodies the catalog endpoints receive and the answers they send. */
final class CatalogDtos {

  private CatalogDtos() {
  }

  /** What an admin sends to add a biller. */
  record BillerRequest(String code, String name, String adapterKey) {
  }

  /** What an admin sends to edit a biller. */
  record BillerChange(String name) {
  }

  /** A field the customer must type, with the pattern its value must match. */
  record FieldRequest(String key, String label, String regex) {
  }

  /** What an admin sends to add a service to a biller. */
  record ServiceRequest(String code, String name, BillerCategory category, BigDecimal minAmount,
      BigDecimal maxAmount, boolean supportsInquiry, List<FieldRequest> fields) {
  }

  /** What an admin sends to edit a service. */
  record ServiceChange(String name, BigDecimal minAmount, BigDecimal maxAmount) {
  }

  /** A field of a service, as the customer sees it. */
  record FieldView(String key, String label, String regex) {
  }

  /** A service with its fields. */
  record ServiceView(UUID id, String code, String name, BillerCategory category,
      BigDecimal minAmount, BigDecimal maxAmount, boolean supportsInquiry, boolean active,
      List<FieldView> fields) {
  }

  /** A biller with its services. */
  record BillerView(UUID id, String code, String name, String adapterKey, boolean active,
      List<ServiceView> services) {
  }
}
