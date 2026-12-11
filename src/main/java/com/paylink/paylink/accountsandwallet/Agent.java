package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** A cash agent's shop. Every agent owns exactly one AGENT wallet (for commission). */
@Entity
@Table(name = "agent")
public class Agent {

  @Id
  private UUID id;

  @Column(nullable = false)
  private String shopName;

  @Column(nullable = false, unique = true)
  private String terminalId;

  /** For JPA only. */
  protected Agent() {
  }

  /** Creates an agent. */
  public Agent(String shopName, String terminalId) {
    this.id = UUID.randomUUID();
    this.shopName = shopName;
    this.terminalId = terminalId;
  }

  public UUID getId() {
    return id;
  }

  public String getShopName() {
    return shopName;
  }

  public String getTerminalId() {
    return terminalId;
  }
}
