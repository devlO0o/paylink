package com.paylink.paylink.reconciliation;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface FinishedPaymentRepository extends JpaRepository<FinishedPayment, UUID> {
}
