package com.paylink.paylink.messaging;

import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentEvent;
import com.paylink.paylink.contract.PaymentEventType;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import java.time.Clock;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Observer of the payment events: saves them for RabbitMQ. Payment Processing is unchanged. */
@Component
class PaymentEventListener {

  private final OutboxRepository outbox;
  private final Clock clock;

  PaymentEventListener(OutboxRepository outbox, Clock clock) {
    this.outbox = outbox;
    this.clock = clock;
  }

  @EventListener
  void on(PaymentCompleted e) {
    save(new PaymentEvent(PaymentEventType.COMPLETED, e.paymentId(), e.customerId(),
        e.serviceId(), e.reference(), e.billAmount(), e.totalAmount(), null, clock.instant()));
  }

  @EventListener
  void on(PaymentFailed e) {
    save(new PaymentEvent(PaymentEventType.FAILED, e.paymentId(), e.customerId(), e.serviceId(),
        e.reference(), e.billAmount(), e.totalAmount(), e.reason(), clock.instant()));
  }

  @EventListener
  void on(PaymentUnknown e) {
    save(new PaymentEvent(PaymentEventType.UNKNOWN, e.paymentId(), e.customerId(), e.serviceId(),
        e.reference(), e.billAmount(), e.totalAmount(), null, clock.instant()));
  }

  private void save(PaymentEvent event) {
    outbox.save(new OutboxEvent(event));
  }
}
