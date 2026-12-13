package com.paylink.paylink.paymentprocessing;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, UUID> {

  Optional<IdempotencyKey> findByWalletIdAndIdempotencyKey(UUID walletId, String idempotencyKey);
}
