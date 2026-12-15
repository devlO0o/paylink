package com.paylink.paylink.billercatalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A company that issues bills and receives payments, like ElectroCo. */
@Entity
@Table(name = "biller")
class Biller {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private String code;

  @Column(nullable = false)
  private String name;

  /** Tells the biller integration which adapter talks to this biller. */
  @Column(nullable = false, updatable = false)
  private String adapterKey;

  @Column(nullable = false)
  private boolean active;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  @Column(nullable = false)
  private Instant updatedAt;

  /** For JPA only. */
  protected Biller() {
  }

  Biller(String code, String name, String adapterKey, Instant now) {
    this.id = UUID.randomUUID();
    this.code = code;
    this.name = name;
    this.adapterKey = adapterKey;
    this.active = true;
    this.createdAt = now;
    this.updatedAt = now;
  }

  UUID getId() {
    return id;
  }

  String getCode() {
    return code;
  }

  String getName() {
    return name;
  }

  String getAdapterKey() {
    return adapterKey;
  }

  boolean isActive() {
    return active;
  }

  void rename(String newName, Instant now) {
    this.name = newName;
    this.updatedAt = now;
  }

  void setActive(boolean active, Instant now) {
    this.active = active;
    this.updatedAt = now;
  }
}
