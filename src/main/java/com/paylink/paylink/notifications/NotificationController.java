package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEventType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Support and admin only: the messages of one payment and their delivery (AC-27-F). */
@RestController
class NotificationController {

  private final NotificationService notifications;

  NotificationController(NotificationService notifications) {
    this.notifications = notifications;
  }

  record NotificationView(PaymentEventType event, Channel channel, String recipient, String body,
      DeliveryStatus status, int attempts, Instant nextAttemptAt, String lastError,
      Instant createdAt, Instant sentAt) {
  }

  @GetMapping("/api/payments/{paymentId}/notifications")
  List<NotificationView> ofPayment(@PathVariable UUID paymentId) {
    return notifications.ofPayment(paymentId).stream().map(n -> new NotificationView(
        n.getEventType(), n.getChannel(), n.getRecipient(), n.getBody(), n.getStatus(),
        n.getAttempts(), n.getNextAttemptAt(), n.getLastError(), n.getCreatedAt(),
        n.getSentAt())).toList();
  }
}
