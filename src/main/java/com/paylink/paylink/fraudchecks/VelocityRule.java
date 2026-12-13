package com.paylink.paylink.fraudchecks;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** How many payments are allowed in the window, and how long more of them block the wallet. */
@ConfigurationProperties("paylink.velocity")
record VelocityRule(int maxPayments, Duration window, Duration blockFor) {
}
