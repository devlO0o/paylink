package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A login: customers log in with their phone, staff and agents with a login name. */
@Entity
@Table(name = "user_account")
class UserAccount {

  @Id
  private UUID id;

  @Column(nullable = false, unique = true, updatable = false)
  private String login;

  @Column(nullable = false)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private Role role;

  @Column(updatable = false)
  private UUID customerId;

  @Column(updatable = false)
  private UUID agentId;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  protected UserAccount() {
  }

  UserAccount(String login, String passwordHash, Role role, UUID customerId, UUID agentId) {
    this.id = UUID.randomUUID();
    this.login = login;
    this.passwordHash = passwordHash;
    this.role = role;
    this.customerId = customerId;
    this.agentId = agentId;
    this.createdAt = Instant.now();
  }

  UUID getId() {
    return id;
  }

  String getLogin() {
    return login;
  }

  String getPasswordHash() {
    return passwordHash;
  }

  Role getRole() {
    return role;
  }

  UUID getCustomerId() {
    return customerId;
  }

  UUID getAgentId() {
    return agentId;
  }
}
