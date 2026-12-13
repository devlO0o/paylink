package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Observer of the payment events. Payment Processing does not know that it exists. */
@Component
class PaymentEventListener {

  private final NotificationService notifications;

  PaymentEventListener(NotificationService notifications) {
    this.notifications = notifications;
  }

  @EventListener
  void on(PaymentCompleted event) {
    notifications.create(PaymentEventType.COMPLETED, event.paymentId(), event.customerId(),
        event.reference(), event.totalAmount(), null);
  }

  @EventListener
  void on(PaymentFailed event) {
    notifications.create(PaymentEventType.FAILED, event.paymentId(), event.customerId(),
        event.reference(), event.totalAmount(), event.reason());
  }

  @EventListener
  void on(PaymentUnknown event) {
    notifications.create(PaymentEventType.UNKNOWN, event.paymentId(), event.customerId(),
        event.reference(), event.totalAmount(), null);
  }
}
