package com.paylink.paylink.feesandcommissions;

import com.paylink.paylink.contract.BillerCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The fee rule of one biller category. The migration creates all four. */
@Entity
@Table(name = "fee_rule")
class FeeRule {

  @Id
  @Enumerated(EnumType.STRING)
  private BillerCategory category;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private FeeType type;

  @Embedded
  private FeeValues values;

  /** For JPA only. */
  protected FeeRule() {
  }

  BillerCategory getCategory() {
    return category;
  }

  FeeType getType() {
    return type;
  }

  FeeValues getValues() {
    return values;
  }

  void setValues(FeeValues values) {
    this.values = values;
  }
}
