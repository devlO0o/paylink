package com.paylink.paylink.notifications;

/** Sends a text message to a phone. Day 4 adds retries and real providers. */
public interface SmsSender {

  /** Sends one SMS. */
  void send(String phone, String message);
}
