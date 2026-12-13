package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface CashDepositRepository extends JpaRepository<CashDeposit, String> {

  // two confirmations of one deposit run one after another, so it is credited once (AC-07-C)
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select d from CashDeposit d where d.reference = :reference and d.agentId = :agentId")
  Optional<CashDeposit> lockOwn(String reference, UUID agentId);
}
