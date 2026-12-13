package com.paylink.paylink.messaging;

import com.paylink.paylink.contract.PaymentEvent;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves the waiting events to RabbitMQ. An event counts as published only after the broker
 * confirmed it. After a crash in between it is sent again, so receivers must ignore repeats.
 */
@Component
public class OutboxRelay {

  private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);
  private static final Duration CONFIRM_WITHIN = Duration.ofSeconds(5);

  private final OutboxRepository outbox;
  private final RabbitTemplate rabbit;
  private final Clock clock;

  OutboxRelay(OutboxRepository outbox, RabbitTemplate rabbit, Clock clock) {
    this.outbox = outbox;
    this.rabbit = rabbit;
    this.clock = clock;
  }

  /** Publishes the waiting events. While RabbitMQ is down they just stay for the next time. */
  @Scheduled(initialDelayString = "${paylink.outbox.poll}",
      fixedDelayString = "${paylink.outbox.poll}")
  public void publishWaiting() {
    List<OutboxEvent> waiting = outbox.findTop100ByPublishedAtIsNullOrderByOccurredAt();
    if (waiting.isEmpty()) {
      return;
    }
    try {
      rabbit.invoke(broker -> {
        waiting.forEach(e -> broker.convertAndSend(PaymentEvent.EXCHANGE, "", e.toEvent()));
        broker.waitForConfirmsOrDie(CONFIRM_WITHIN.toMillis());
        return null;
      });
    } catch (AmqpException e) {
      LOG.warn("{} payment events wait, RabbitMQ did not take them: {}", waiting.size(),
          e.getMessage());
      return;
    }
    waiting.forEach(e -> e.published(clock.instant()));
    outbox.saveAll(waiting);
  }
}
