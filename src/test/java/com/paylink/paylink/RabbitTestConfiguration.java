package com.paylink.paylink;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/** Starts one real RabbitMQ for tests that need the broker. */
@TestConfiguration(proxyBeanMethods = false)
public class RabbitTestConfiguration {

  @Bean
  @ServiceConnection
  RabbitMQContainer rabbit() {
    return new RabbitMQContainer("rabbitmq:4-management-alpine");
  }
}
