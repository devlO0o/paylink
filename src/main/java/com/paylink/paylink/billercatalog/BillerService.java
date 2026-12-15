package com.paylink.paylink.billercatalog;

import com.paylink.paylink.contract.BillerCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** One thing a customer can pay at a biller, like "electricity bill". */
@Entity
@Table(name = "biller_service")
class BillerService {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID billerId;

  @Column(nullable = false, updatable = false)
  private String code;

  @Column(nullable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private BillerCategory category;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal minAmount;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal maxAmount;

  @Column(nullable = false, updatable = false)
  private boolean supportsInquiry;

  @Column(nullable = false)
  private boolean active;

  /** For JPA only. */
  protected BillerService() {
  }

  BillerService(UUID billerId, String code, String name, BillerCategory category,
      BigDecimal minAmount, BigDecimal maxAmount, boolean supportsInquiry) {
    this.id = UUID.randomUUID();
    this.billerId = billerId;
    this.code = code;
    this.name = name;
    this.category = category;
    this.minAmount = minAmount;
    this.maxAmount = maxAmount;
    this.supportsInquiry = supportsInquiry;
    this.active = true;
  }

  UUID getId() {
    return id;
  }

  UUID getBillerId() {
    return billerId;
  }

  String getCode() {
    return code;
  }

  String getName() {
    return name;
  }

  BillerCategory getCategory() {
    return category;
  }

  BigDecimal getMinAmount() {
    return minAmount;
  }

  BigDecimal getMaxAmount() {
    return maxAmount;
  }

  boolean isSupportsInquiry() {
    return supportsInquiry;
  }

  boolean isActive() {
    return active;
  }

  void change(String newName, BigDecimal newMin, BigDecimal newMax) {
    this.name = newName;
    this.minAmount = newMin;
    this.maxAmount = newMax;
  }

  void setActive(boolean active) {
    this.active = active;
  }
}
