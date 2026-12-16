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

  /** The sums of the payments that were completed in a period. */
  record CompletedSums(long payments, BigDecimal total, BigDecimal fees, BigDecimal commissions) {
  }

  @Query("select count(p), coalesce(sum(p.totalAmount), 0), coalesce(sum(p.feeAmount), 0),"
      + " coalesce(sum(p.commissionAmount), 0) from Payment p"
      + " where p.status = COMPLETED and p.completedAt >= :start and p.completedAt < :end")
  CompletedSums sumCompleted(Instant start, Instant end);

  /** How many payments of one service the biller refused. */
  record ServiceFailures(UUID serviceId, long failed) {
  }

  // a refused payment does not change any more, so updatedAt is when it failed
  @Query("select p.serviceId, count(p) from Payment p where p.status in (FAILED, REFUNDED)"
      + " and p.updatedAt >= :start and p.updatedAt < :end group by p.serviceId")
  List<ServiceFailures> countFailed(Instant start, Instant end);
}
