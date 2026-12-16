package com.paylink.paylink.paymentprocessing;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PaymentStatusChangeRepository extends JpaRepository<PaymentStatusChange, UUID> {

  List<PaymentStatusChange> findByPaymentIdOrderByChangedAt(UUID paymentId);
}
