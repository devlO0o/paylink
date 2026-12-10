package com.paylink.paylink.accountsandwallet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

  List<LedgerEntry> findByPaymentId(UUID paymentId);

  List<LedgerEntry> findByWalletIdOrderByCreatedAtAsc(UUID walletId);
}
