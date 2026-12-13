package com.paylink.paylink.notifications;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends the waiting messages, away from the payment, so a provider that is down never touches a
 * payment or the wallet (AC-27-D).
 */
// shortcut: two app instances would both send, lock the rows before running more than one
@Component
@EnableScheduling
@EnableConfigurationProperties(NotificationSettings.class)
class NotificationDispatcher {

  private static final Logger LOG = LoggerFactory.getLogger(NotificationDispatcher.class);

  private final NotificationRepository notifications;
  private final Map<Channel, NotificationSender> senders;
  private final NotificationSettings settings;
  private final Clock clock;

  NotificationDispatcher(NotificationRepository notifications, List<NotificationSender> senders,
      NotificationSettings settings, Clock clock) {
    this.notifications = notifications;
    this.senders = senders.stream()
        .collect(Collectors.toMap(NotificationSender::channel, Function.identity()));
    this.settings = settings;
    this.clock = clock;
  }

  @Scheduled(initialDelayString = "${paylink.notifications.poll}",
      fixedDelayString = "${paylink.notifications.poll}")
  void sendDue() {
    notifications.findTop100ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
        DeliveryStatus.PENDING, clock.instant()).forEach(this::send);
  }

  private void send(Notification notification) {
    try {
      senders.get(notification.getChannel())
          .send(notification.getRecipient(), notification.getBody());
      notification.sent(clock.instant());
    } catch (RuntimeException e) {
      notification.failed(e.getMessage(), settings.retryAfter());
      if (notification.getStatus() == DeliveryStatus.UNDELIVERED) {
        LOG.error("{} {} of payment {} is undelivered after {} tries: {}",
            notification.getChannel(), notification.getId(), notification.getPaymentId(),
            notification.getAttempts(), e.getMessage());
      }
    }
    notifications.save(notification);
  }
}
