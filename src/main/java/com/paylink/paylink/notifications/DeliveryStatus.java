package com.paylink.paylink.notifications;

/** Where a message is. UNDELIVERED means the first try and all retries failed. */
enum DeliveryStatus {
  PENDING,
  SENT,
  UNDELIVERED
}
