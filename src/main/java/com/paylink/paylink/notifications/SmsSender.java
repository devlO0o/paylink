package com.paylink.paylink.notifications;

/** Sends a text message to a phone. */
public interface SmsSender {

  /** Sends one SMS. Throws when the provider is down. */
  void send(String phone, String message);
}
