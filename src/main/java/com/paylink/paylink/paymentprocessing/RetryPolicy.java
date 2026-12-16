package com.paylink.paylink.paymentprocessing;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** When the biller is asked again, counted from when the payment became unknown. */
@ConfigurationProperties("paylink.payments")
record RetryPolicy(List<Duration> retryAfter) {

  int maxAttempts() {
    return retryAfter.size();
  }
}
