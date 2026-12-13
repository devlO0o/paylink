package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface AgentRepository extends JpaRepository<Agent, UUID> {

  boolean existsByTerminalId(String terminalId);

  // changes of one agent's allowance run one after another, so it is never used twice
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Agent a where a.id = :id")
  Optional<Agent> lockById(UUID id);
}
