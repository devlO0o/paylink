package com.paylink.paylink.paymentprocessing;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PaymentStatusChangeRepository extends JpaRepository<PaymentStatusChange, UUID> {
}
