package com.paylink.paylink.notifications;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Fake SMS provider: writes the message to the log, or fails while it is set to be down. */
// shortcut: OTPs appear in the log, replace with a real provider before any real use
@Component
class LoggingSmsSender implements SmsSender {

  private static final Logger LOG = LoggerFactory.getLogger(LoggingSmsSender.class);

  private final boolean down;

  LoggingSmsSender(@Value("${paylink.sms.down}") boolean down) {
    this.down = down;
  }

  @Override
  public void send(String phone, String message) {
    if (down) {
      throw new IllegalStateException("SMS provider is down");
    }
    LOG.info("FAKE SMS to {}: {}", phone, message);
  }
}
