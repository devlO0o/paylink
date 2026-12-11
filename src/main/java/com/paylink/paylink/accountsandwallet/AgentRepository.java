package com.paylink.paylink.accountsandwallet;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AgentRepository extends JpaRepository<Agent, UUID> {

  boolean existsByTerminalId(String terminalId);
}
