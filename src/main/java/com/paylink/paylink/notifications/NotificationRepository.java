package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEventType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationRepository extends JpaRepository<Notification, UUID> {

  boolean existsByPaymentIdAndEventType(UUID paymentId, PaymentEventType eventType);

  List<Notification> findByPaymentIdOrderByCreatedAtAscChannelAsc(UUID paymentId);

  List<Notification> findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
      DeliveryStatus status, Instant now);
}
