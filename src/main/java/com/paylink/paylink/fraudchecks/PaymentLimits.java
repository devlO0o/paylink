package com.paylink.paylink.fraudchecks;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single row with the current limits. The migration creates it. */
@Entity
@Table(name = "payment_limits")
class PaymentLimits {

  static final int ONLY_ID = 1;

  @Id
  private int id = ONLY_ID;

  @Embedded
  private LimitValues values;

  /** For JPA only. */
  protected PaymentLimits() {
  }

  PaymentLimits(LimitValues values) {
    this.values = values;
  }

  LimitValues getValues() {
    return values;
  }

  void setValues(LimitValues values) {
    this.values = values;
  }
}
