package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEventType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The text of one event on one channel. */
@Entity
@Table(name = "notification_template")
class NotificationTemplate {

  @Id
  private int id;

  @Enumerated(EnumType.STRING)
  private PaymentEventType eventType;

  @Enumerated(EnumType.STRING)
  private Channel channel;

  private String body;

  Channel getChannel() {
    return channel;
  }

  /** The reason goes in last: it comes from a biller and could contain a placeholder itself. */
  String fill(String reference, String total, String reason) {
    return body.replace("{reference}", reference).replace("{total}", total)
        .replace("{reason}", reason == null ? "the biller refused it" : reason);
  }
}
