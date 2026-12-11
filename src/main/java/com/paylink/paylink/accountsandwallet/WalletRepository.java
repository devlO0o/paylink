package com.paylink.paylink.accountsandwallet;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface WalletRepository extends JpaRepository<Wallet, UUID> {

  // SELECT ... FOR UPDATE: operations on one wallet run one after another (HC-04).
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select w from Wallet w where w.id = :id")
  Optional<Wallet> lockById(UUID id);

  Optional<Wallet> findByWalletTypeAndOwnerId(WalletType walletType, UUID ownerId);

  Optional<Wallet> findBySystemCode(String systemCode);
}
