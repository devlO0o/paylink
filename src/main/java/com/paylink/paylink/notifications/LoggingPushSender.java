package com.paylink.paylink.notifications;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Fake push provider: writes to the log, because customers have no registered devices. */
@Component
class LoggingPushSender implements NotificationSender {

  private static final Logger LOG = LoggerFactory.getLogger(LoggingPushSender.class);

  @Override
  public Channel channel() {
    return Channel.PUSH;
  }

  @Override
  public void send(String recipient, String body) {
    LOG.info("FAKE PUSH to {}: {}", recipient, body);
  }
}
