package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEvent;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Argument;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Receives the payment events from RabbitMQ and writes the customer's messages. */
@Component
class PaymentEventReceiver {

  private final NotificationService notifications;

  PaymentEventReceiver(NotificationService notifications) {
    this.notifications = notifications;
  }

  @RabbitListener(bindings = @QueueBinding(
      value = @Queue(name = "notifications", durable = "true", arguments = {
          @Argument(name = "x-dead-letter-exchange", value = ""),
          @Argument(name = "x-dead-letter-routing-key", value = PaymentEvent.DEAD_LETTERS)}),
      exchange = @Exchange(name = PaymentEvent.EXCHANGE, type = ExchangeTypes.FANOUT)))
  void on(PaymentEvent event) {
    notifications.create(event);
  }
}
