package com.paylink.paylink.notifications;

/** Delivers messages on one channel. Throws when the provider does not take the message. */
interface NotificationSender {

  Channel channel();

  void send(String recipient, String body);
}
