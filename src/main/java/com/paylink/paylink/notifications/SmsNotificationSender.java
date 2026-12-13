package com.paylink.paylink.notifications;

import org.springframework.stereotype.Component;

/** Sends messages through the same SMS provider as the one-time codes. */
@Component
class SmsNotificationSender implements NotificationSender {

  private final SmsSender sms;

  SmsNotificationSender(SmsSender sms) {
    this.sms = sms;
  }

  @Override
  public Channel channel() {
    return Channel.SMS;
  }

  @Override
  public void send(String recipient, String body) {
    sms.send(recipient, body);
  }
}
