package com.paylink.paylink.feesandcommissions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PromotionRepository extends JpaRepository<Promotion, UUID> {

  List<Promotion> findByBillerIdAndEndsAtAfter(UUID billerId, Instant now);

  List<Promotion> findAllByOrderByStartsAtDesc();

  // a cancelled promotion has an empty window, so it overlaps nothing
  @Query("select count(p) > 0 from Promotion p where p.billerId = :billerId"
      + " and p.startsAt < :endsAt and p.endsAt > :startsAt and p.endsAt > p.startsAt")
  boolean overlaps(UUID billerId, Instant startsAt, Instant endsAt);
}
