package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.CustomerContacts;
import com.paylink.paylink.contract.PaymentEvent;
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
  void create(PaymentEvent event) {
    if (notifications.existsByPaymentIdAndEventType(event.paymentId(), event.type())) {
      return;
    }
    String phone = contacts.phoneOf(event.customerId());
    for (NotificationTemplate template : templates.findByEventType(event.type())) {
      String body = template.fill(event.reference(), event.totalAmount().toPlainString(),
          event.reason());
      notifications.save(new Notification(event.paymentId(), event.customerId(), event.type(),
          template.getChannel(), phone, body, clock.instant()));
    }
  }

  @Transactional(readOnly = true)
  List<Notification> ofPayment(UUID paymentId) {
    return notifications.findByPaymentIdOrderByCreatedAtAscChannelAsc(paymentId);
  }
}
