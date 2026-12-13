package com.paylink.paylink.notifications;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** When a failed message is tried again, counted from when it was created. */
@ConfigurationProperties("paylink.notifications")
record NotificationSettings(List<Duration> retryAfter) {
}
