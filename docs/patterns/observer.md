# Observer: payment events and notifications

- **Folders:** `src/main/java/com/paylink/paylink/notifications`, `messaging`, `reconciliation`
- **Commits:** `da893f9` (failing tests), `cc9ab7e` (listener inside the app), `45a07ab` (failing tests), `826b3a5` (RabbitMQ)
- **AI:** Claude Code, Claude Opus 5.5

## The problem

When a payment finishes, the customer gets an SMS and a push message, and reconciliation must know about it. If Payment Processing called these modules, it would have to know each of them, and an SMS provider that is down could break a payment (hard case 5).

## The code before

In the first version (`cc9ab7e`) the notifications module listened inside the app:

```java
@Component
class PaymentEventListener {
  @EventListener
  void on(PaymentCompleted event) {
    notifications.create(PaymentEventType.COMPLETED, event.paymentId(), event.customerId(),
        event.reference(), event.totalAmount(), null);
  }
}
```

Payment Processing already did not know this class. But if saving the messages failed, the event was lost.

## The prompt and the answer

There was no separate refactoring prompt. I answered the AI's questions, for example what happens while RabbitMQ is down, and approved a written design. My approval was: "Approve, build it all".

The AI kept the events and put an outbox table and RabbitMQ behind them. Payment Processing did not change.

## The final code

One observer inside the app saves every event:

```java
@EventListener
void on(PaymentCompleted e) {
  save(new PaymentEvent(PaymentEventType.COMPLETED, e.paymentId(), e.customerId(),
      e.serviceId(), e.reference(), e.billAmount(), e.totalAmount(), null, clock.instant()));
}
```

RabbitMQ copies it to the queue of each receiver, which is the same idea between modules:

```java
@RabbitListener(bindings = @QueueBinding(
    value = @Queue(name = "reconciliation", durable = "true", ...),
    exchange = @Exchange(name = PaymentEvent.EXCHANGE, type = ExchangeTypes.FANOUT)))
void on(PaymentEvent event) {
  // an unknown payment is not finished, its result comes in a later event
  if (event.type() != PaymentEventType.UNKNOWN && !payments.existsById(event.paymentId())) {
    payments.save(new FinishedPayment(event));
  }
}
```

## Critique (draft, to be edited by Thomas William)

**Wrong**
- The AI first added the wrong library, `spring-boot-starter-amqp`. In our Spring Boot version the one for RabbitMQ is `spring-boot-starter-rabbitmq`. It was found before the commit by checking the library's content.

**Different from our diagram**
- The class diagram has its own `PaymentEventPublisher` with `subscribe` and `unsubscribe`. Spring already does this, so we did not write it.
- The diagram also has an `AuditLogListener`. The wallet writes its audit records in its own transaction instead, so a money movement can never be saved without one.

**Risky**
- An event is published just after the payment's transaction. If the app stops in between, that event is lost, even with the outbox.
- An event can arrive twice. Every receiver must handle that, and a new one that forgets it would work twice.
- It is harder to see who reacts to a payment, because no code calls the receivers directly.
- Three containers are needed instead of two. For our size the version inside the app would be enough. We use RabbitMQ because the brief asks for it and to show what it adds.
