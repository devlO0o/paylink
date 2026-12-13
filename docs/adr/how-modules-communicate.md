# ADR: How modules communicate

- **Status:** proposed, waits for the team's review
- **Date:** 13 December 2026
- **Author:** Thomas William

## Context

PayLink is one application with separate modules. Some steps of a payment need an answer before the payment can go on: the fee, the fraud checks, the hold. Other work happens after the payment: the customer's SMS, and the list for nightly reconciliation.

That second group must never break a payment. Hard case 5 says the payment still completes while the SMS provider is down. The brief also asks us to move Notifications and Reconciliation to a message broker in Phase 2.

## Options

| | A. Direct calls | B. Events inside the app | C. Events through RabbitMQ |
|---|---|---|---|
| Caller gets an answer | Yes, at once | No | No |
| Caller knows the receiver | Yes, through an interface | No | No |
| A slow or failing receiver | Slows or breaks the caller | Still runs in the caller's thread, so it can slow it | Does not touch the caller |
| The receiver is down | The call fails | The event is lost | The event waits in the queue |
| Both sides in one transaction | Possible | Possible | No: the receiver is a little behind |
| New receiver | Change the caller | Add a listener | Add a queue and a listener |
| Can become a separate service | No | No | Yes |
| What we must run | Nothing | Nothing | RabbitMQ |

## Decision

We use all three, each for what it is good at:

1. **Direct calls through interfaces in `contract`** when the payment needs the answer: `FeeCalculator`, `FraudChain`, `WalletLookup`, `BillerGateway`, `ServiceCatalog`. Money must be correct at that moment, so waiting for a message is not acceptable.
2. **Events inside the app** for "this happened": Payment Processing publishes `PaymentCompleted`, `PaymentFailed` and `PaymentUnknown`, and does not know who listens.
3. **RabbitMQ** between those events and the two modules that react to them:

```
PaymentService -> event -> outbox table -> RabbitMQ exchange "payment-events"
                                            |-> queue "notifications"  -> SMS and push
                                            |-> queue "reconciliation" -> finished payments
```

**Outbox.** The event is saved in `payment_event_outbox` first. A job sends it and marks it published only after RabbitMQ confirmed it. While RabbitMQ is down, payments go on and the events wait.

**Repeats.** A crash between sending and marking sends an event twice. So each receiver ignores an event it already has, with a unique key in its own table.

**Messages that keep failing.** After 3 retries they go to the queue `dead-letters`, so one bad message does not block the others.

## Why not the others

- **Only direct calls:** an SMS problem would become a payment problem.
- **Only events inside the app:** an event is lost when its receiver fails or the app stops, and neither module could become its own service.
- **Everything through the broker:** a payment would wait for several messages just to know its fee, and one database transaction could no longer protect the wallet.
- **Kafka instead of RabbitMQ:** strong at very large streams that are read again later. We have two receivers that each handle an event once, and RabbitMQ gives queues, retries and dead letters with one small container.

## Consequences

**Good**
- A broken SMS provider or broker does not stop payments. Tests cover both.
- A new receiver needs no change in Payment Processing.

**Bad**
- One more container to run, and a problem is harder to follow across queues.
- Messages arrive a moment after the payment, up to about 6 seconds with our settings.

**Known limits**
- Payment Processing publishes its event just **after** its transaction. If the app stops in between, that one event is never saved. Publishing inside the transaction would close this gap. That is a change in Payment Processing.
- With more than one copy of the app, two jobs could send the same waiting event. The receivers ignore the repeat, but the SMS job would also need a lock first.
- All modules still share one application and one database. This is an event-driven style, not separate services.

## Where it is in the code

| Part | Place |
|---|---|
| Interfaces and events | `contract` |
| Outbox, sender, exchange | `messaging` |
| Receivers | `notifications/PaymentEventReceiver`, `reconciliation/PaymentEventReceiver` |
| Tests | `messaging/EventDrivenTest`, `notifications/NotificationTest` |
