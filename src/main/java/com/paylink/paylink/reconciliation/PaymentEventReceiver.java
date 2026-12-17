
package com.paylink.paylink.reconciliation;

import com.paylink.paylink.contract.PaymentEvent;
import com.paylink.paylink.contract.PaymentEventType;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Argument;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Tracks finished and unresolved payments for reconciliation. */
@Component("reconciliationEventReceiver")
class PaymentEventReceiver {

  private final FinishedPaymentRepository payments;
  private final PendingPaymentStore pending;
  private final JdbcTemplate jdbc;

  PaymentEventReceiver(FinishedPaymentRepository payments,
      PendingPaymentStore pending, JdbcTemplate jdbc) {
    this.payments = payments;
    this.pending = pending;
    this.jdbc = jdbc;
  }

  @Transactional
  @RabbitListener(bindings = @QueueBinding(
      value = @Queue(name = "reconciliation", durable = "true", arguments = {
          @Argument(name = "x-dead-letter-exchange", value = ""),
          @Argument(name = "x-dead-letter-routing-key", value = PaymentEvent.DEAD_LETTERS)}),
      exchange = @Exchange(name = PaymentEvent.EXCHANGE, type = ExchangeTypes.FANOUT)))
  void on(PaymentEvent event) {
    jdbc.execute("LOCK TABLE reconciliation_pending IN SHARE ROW EXCLUSIVE MODE");

    if (event.type() == PaymentEventType.UNKNOWN) {
      pending.remember(event);
      return;
    }

    if (!payments.existsById(event.paymentId())) {
      payments.saveAndFlush(new FinishedPayment(event));
    }

    pending.remove(event.paymentId());
  }
}
