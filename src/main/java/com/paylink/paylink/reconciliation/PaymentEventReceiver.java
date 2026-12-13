package com.paylink.paylink.reconciliation;

import com.paylink.paylink.contract.PaymentEvent;
import com.paylink.paylink.contract.PaymentEventType;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Argument;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Keeps reconciliation's own list of finished payments, for the nightly check. */
@Component("reconciliationEventReceiver")
class PaymentEventReceiver {

  private final FinishedPaymentRepository payments;

  PaymentEventReceiver(FinishedPaymentRepository payments) {
    this.payments = payments;
  }

  @RabbitListener(bindings = @QueueBinding(
      value = @Queue(name = "reconciliation", durable = "true", arguments = {
          @Argument(name = "x-dead-letter-exchange", value = ""),
          @Argument(name = "x-dead-letter-routing-key", value = PaymentEvent.DEAD_LETTERS)}),
      exchange = @Exchange(name = PaymentEvent.EXCHANGE, type = ExchangeTypes.FANOUT)))
  void on(PaymentEvent event) {
    // an unknown payment is not finished, its result comes in a later event
    if (event.type() != PaymentEventType.UNKNOWN && !payments.existsById(event.paymentId())) {
      payments.save(new FinishedPayment(event));
    }
  }
}
