package com.paylink.paylink.notifications;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Fake SMS provider: writes the message to the log instead of sending it. */
// shortcut: OTPs appear in the log, replace with a real provider before any real use (Day 4)
@Component
class LoggingSmsSender implements SmsSender {

  private static final Logger LOG = LoggerFactory.getLogger(LoggingSmsSender.class);

  @Override
  public void send(String phone, String message) {
    LOG.info("FAKE SMS to {}: {}", phone, message);
  }
}
