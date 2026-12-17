
package com.paylink.paylink.billerintegration;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/** How long a biller may take, and where each biller is. */
@ConfigurationProperties("paylink.billers")
record BillerSettings(
    Duration timeout,
    Endpoint electroco,
    Endpoint aquaco) {

  /** Explicitly tells Spring to use the canonical constructor. */
  @ConstructorBinding
  BillerSettings {
  }

  /** Keeps existing tests compatible with the original settings. */
  BillerSettings(Duration timeout, Endpoint electroco) {
    this(timeout, electroco, new Endpoint("http://localhost:9102"));
  }

  /** The address of one biller. */
  record Endpoint(String baseUrl) {
  }
}
