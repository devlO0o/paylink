package com.paylink.paylink;

import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The clock of the time-based rules, so tests can set the time. */
@Configuration
class ClockConfig {

  @Bean
  Clock clock() {
    // Postgres keeps microseconds, so a saved time stays equal to the one in memory
    return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
  }
}
