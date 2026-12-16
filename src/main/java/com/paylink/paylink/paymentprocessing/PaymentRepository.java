package com.paylink.paylink.paymentprocessing;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface PaymentRepository extends JpaRepository<Payment, UUID> {

  // SELECT ... FOR UPDATE: changes of one payment run one after another
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Payment p where p.id = :id")
  Optional<Payment> lockById(UUID id);

  Optional<Payment> findByReference(String reference);

  List<Payment> findTop100ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAt(PaymentStatus status,
      Instant time);

  List<Payment> findTop100ByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAt(
      PaymentStatus status, Instant time);

  @Query("select coalesce(sum(p.billAmount), 0) from Payment p where p.customerId = :customerId"
      + " and p.createdAt >= :since and p.status not in :excluded")
  BigDecimal sumBills(UUID customerId, Instant since, List<PaymentStatus> excluded);

  int countByCustomerIdAndCreatedAtGreaterThanEqual(UUID customerId, Instant since);
}
