package com.paylink.paylink.messaging;

import com.paylink.paylink.contract.PaymentEvent;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The shared parts in RabbitMQ. Each receiver declares its own queue next to its listener. */
@Configuration
class RabbitConfig {

  @Bean
  FanoutExchange paymentEvents() {
    return new FanoutExchange(PaymentEvent.EXCHANGE);
  }

  @Bean
  Queue deadLetters() {
    return new Queue(PaymentEvent.DEAD_LETTERS);
  }

  @Bean
  MessageConverter jsonMessages() {
    return new JacksonJsonMessageConverter();
  }
}
