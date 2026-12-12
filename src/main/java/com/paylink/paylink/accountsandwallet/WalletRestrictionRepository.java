package com.paylink.paylink.accountsandwallet;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface WalletRestrictionRepository extends JpaRepository<WalletRestriction, UUID> {

  @Query("select count(r) > 0 from WalletRestriction r where r.walletId = :walletId"
      + " and r.liftedAt is null and r.startsAt <= :now"
      + " and (r.endsAt is null or r.endsAt > :now)")
  boolean isRestricted(UUID walletId, Instant now);

  @Query("select r from WalletRestriction r where r.walletId = :walletId"
      + " and r.liftedAt is null and r.startsAt <= :now"
      + " and (r.endsAt is null or r.endsAt > :now) order by r.startsAt")
  List<WalletRestriction> findActive(UUID walletId, Instant now);
}
