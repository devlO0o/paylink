package com.paylink.paylink.billercatalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** Something the customer must type to pay a service, like the meter number. */
@Entity
@Table(name = "service_input_field")
class ServiceInputField {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private UUID serviceId;

  @Column(nullable = false, updatable = false)
  private String fieldKey;

  @Column(nullable = false, updatable = false)
  private String label;

  @Column(nullable = false, updatable = false)
  private String validationRegex;

  @Column(nullable = false, updatable = false)
  private int sortOrder;

  /** For JPA only. */
  protected ServiceInputField() {
  }

  ServiceInputField(UUID serviceId, String fieldKey, String label, String validationRegex,
      int sortOrder) {
    this.id = UUID.randomUUID();
    this.serviceId = serviceId;
    this.fieldKey = fieldKey;
    this.label = label;
    this.validationRegex = validationRegex;
    this.sortOrder = sortOrder;
  }

  String getFieldKey() {
    return fieldKey;
  }

  String getLabel() {
    return label;
  }

  String getValidationRegex() {
    return validationRegex;
  }
}
