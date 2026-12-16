package com.paylink.paylink.billerintegration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** How long a biller may take, and where each biller is. */
@ConfigurationProperties("paylink.billers")
record BillerSettings(Duration timeout, Endpoint electroco) {

  /** The address of one biller. */
  record Endpoint(String baseUrl) {
  }
}
