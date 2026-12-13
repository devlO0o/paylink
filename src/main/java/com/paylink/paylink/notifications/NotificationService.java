package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.CustomerContacts;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Writes the messages of a payment event. {@link NotificationDispatcher} sends them later. */
@Service
class NotificationService {

  private final NotificationRepository notifications;
  private final NotificationTemplateRepository templates;
  private final CustomerContacts contacts;
  private final Clock clock;

  NotificationService(NotificationRepository notifications,
      NotificationTemplateRepository templates, CustomerContacts contacts, Clock clock) {
    this.notifications = notifications;
    this.templates = templates;
    this.contacts = contacts;
    this.clock = clock;
  }

  /** One message per channel that has a text for this event. An event that repeats is ignored. */
  @Transactional
  void create(PaymentEventType type, UUID paymentId, UUID customerId, String reference,
      BigDecimal total, String reason) {
    if (notifications.existsByPaymentIdAndEventType(paymentId, type)) {
      return;
    }
    String phone = contacts.phoneOf(customerId);
    for (NotificationTemplate template : templates.findByEventType(type)) {
      notifications.save(new Notification(paymentId, customerId, type, template.getChannel(),
          phone, template.fill(reference, total.toPlainString(), reason), clock.instant()));
    }
  }

  @Transactional(readOnly = true)
  List<Notification> ofPayment(UUID paymentId) {
    return notifications.findByPaymentIdOrderByCreatedAtAscChannelAsc(paymentId);
  }
}
