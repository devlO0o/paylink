package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface PaymentRepository extends JpaRepository<Payment, UUID> {

  @Query("select coalesce(sum(p.billAmount), 0) from Payment p where p.customerId = :customerId"
      + " and p.createdAt >= :since and p.status not in :excluded")
  BigDecimal sumBills(UUID customerId, Instant since, List<PaymentStatus> excluded);

  int countByCustomerIdAndCreatedAtGreaterThanEqual(UUID customerId, Instant since);
}
