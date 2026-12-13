package com.paylink.paylink.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.paylink.paylink.RabbitTestConfiguration;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/** Payment events travel through the outbox and RabbitMQ to both receivers. */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=true")
@Import({TestcontainersConfiguration.class, RabbitTestConfiguration.class})
class EventDrivenTest {

  private static final BigDecimal BILL = new BigDecimal("350.00");
  private static final BigDecimal TOTAL = new BigDecimal("352.50");

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private OutboxRelay relay;

  @Autowired
  private RabbitTemplate rabbit;

  @Autowired
  private RabbitMQContainer broker;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  private final UUID paymentId = UUID.randomUUID();
  private final UUID serviceId = UUID.randomUUID();
  private final String reference = "P-" + paymentId;
  private UUID customerId;

  @BeforeEach
  void newCustomer() {
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
  }

  private void complete() {
    events.publishEvent(new PaymentCompleted(paymentId, customerId, serviceId, reference, BILL,
        TOTAL));
  }

  private int count(String table, String condition) {
    return jdbc.queryForObject("select count(*) from " + table + " where payment_id = ?"
        + condition, Integer.class, paymentId);
  }

  private void awaitMessages(int notifications, int reconciliation) {
    await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
      assertThat(count("notification", "")).isEqualTo(notifications);
      assertThat(count("reconciliation_payment", "")).isEqualTo(reconciliation);
    });
  }

  @Test
  void completedPaymentReachesNotificationsAndReconciliation() {
    complete();
    assertThat(count("payment_event_outbox", " and published_at is null")).isEqualTo(1);

    relay.publishWaiting();

    awaitMessages(2, 1);
    assertThat(count("payment_event_outbox", " and published_at is null")).isZero();
    assertThat(jdbc.queryForMap("select reference, service_id, bill_amount, status"
        + " from reconciliation_payment where payment_id = ?", paymentId))
        .containsEntry("reference", reference).containsEntry("service_id", serviceId)
        .containsEntry("bill_amount", BILL).containsEntry("status", "COMPLETED");
  }

  @Test
  void unknownPaymentWaitsForItsFinalResultInReconciliation() {
    events.publishEvent(new PaymentUnknown(paymentId, customerId, serviceId, reference, BILL,
        TOTAL));
    relay.publishWaiting();
    awaitMessages(2, 0);

    events.publishEvent(new PaymentFailed(paymentId, customerId, serviceId, reference, BILL,
        TOTAL, "no such bill"));
    relay.publishWaiting();

    awaitMessages(4, 1);
    assertThat(count("reconciliation_payment", " and status = 'FAILED'")).isEqualTo(1);
  }

  @Test
  void eventDeliveredTwiceIsHandledOnce() {
    complete();
    complete();
    relay.publishWaiting();
    awaitMessages(2, 1);

    // both copies were taken from the queues, and neither ended as a dead letter
    await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
      assertThat(waiting("notifications")).isZero();
      assertThat(waiting("reconciliation")).isZero();
    });
    awaitMessages(2, 1);
    assertThat(deadLetterOf(paymentId)).isFalse();
  }

  private long waiting(String queue) {
    return rabbit.execute(channel -> channel.messageCount(queue));
  }

  private boolean deadLetterOf(UUID payment) {
    for (var dead = rabbit.receive("dead-letters"); dead != null;
        dead = rabbit.receive("dead-letters")) {
      if (new String(dead.getBody()).contains(payment.toString())) {
        return true;
      }
    }
    return false;
  }

  @Test
  void eventsWaitWhileTheBrokerIsDown() throws Exception {
    broker.execInContainer("rabbitmqctl", "stop_app");
    try {
      complete();
      relay.publishWaiting(); // does not throw

      assertThat(count("payment_event_outbox", " and published_at is null")).isEqualTo(1);
    } finally {
      broker.execInContainer("rabbitmqctl", "start_app");
    }

    await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
      relay.publishWaiting();
      assertThat(count("payment_event_outbox", " and published_at is null")).isZero();
    });
    awaitMessages(2, 1);
  }

  @Test
  void messageThatAlwaysFailsEndsInTheDeadLetterQueue() {
    customerId = UUID.randomUUID(); // no such customer, so there is no phone to write to
    complete();
    relay.publishWaiting();

    await().atMost(Duration.ofSeconds(30)).until(() -> deadLetterOf(paymentId));
    awaitMessages(0, 1); // the other receiver is not touched
  }
}
