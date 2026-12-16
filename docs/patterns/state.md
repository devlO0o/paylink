# State: the payment life cycle

- **Folder:** `src/main/java/com/paylink/paylink/paymentprocessing`
- **Commits:** `690c373` (failing tests), `9bf9dd7` (code with `if`), `b40483a` (refactoring), `e1f0084` (fix after my review)
- **AI:** Claude Code, Claude Opus 5.5

## The problem

A payment has 8 states and 7 events, so there are 56 combinations, and only 9 of them are allowed. This code moves money. If one wrong combination passes, a payment can be refunded after the biller took it, or completed twice. The most dangerous one is refunding an `UNKNOWN` payment, because the biller may have received it.

## The code before

In the first version (`9bf9dd7`) every event checked the state with an `if`:

```java
public void refund() {
  if (status != PaymentStatus.FAILED) {
    throw notAllowed("refund");
  }
  status = PaymentStatus.REFUNDED;
}
```

It was short and all 56 tests passed. But the safe answer had to be written again in every method. A new event without its `if` would be allowed from every state.

## The prompt and the answer

My refactoring prompt:

```
now refactor Payment.java to the state pattern like the class diagram in
05-payment-processing.mmd

- the behavior stays the same and dont touch the test
- the base class refuses everything and each state allows only its own
  transitions
- only the state part, nothing from step 2

in the end tell me what got better and what got worse than the if version
```

The AI made a base class that refuses every event, and one class for each state (`b40483a`). It also said that for 9 transitions the `if` version is simpler.

In that answer a state changed the payment through this method:

```java
void changeState(PaymentState next) {
  state = next;
}
```

It had no check, and any class in the package could call it. So I sent a second prompt:

```
one problem before step 2. changeState() has no check and any class in the
package can call it, so the payment service could skip all the rules.

make every state return the next state instead, and only Payment changes its
own state. remove changeState()

- the behavior stays the same and dont touch the test
- nothing from step 2
```

## The final code

```java
abstract class PaymentState {            // refuses every event
  PaymentState confirm(String billerRef) {
    throw notAllowed("confirm");
  }

  PaymentState refund() {
    throw notAllowed("refund");
  }
  // the other 5 events are the same
}
```

```java
class UnknownState extends PaymentState {   // opens only what it allows
  @Override
  PaymentState confirm(String billerRef) {
    return new CompletedState();
  }

  @Override
  PaymentState refuse(String reason) {
    return new FailedState();
  }
  // no refund() here, so it stays refused
}
```

Only `Payment` changes itself. The database keeps the state as text, so `state()` turns it back into its class:

```java
public void confirm(String billerRef) {
  status = state().confirm(billerRef).status();
  ...
}
```

## Critique

**My main point:** the biggest problem was `changeState()`. The pattern was there to protect the rules, and this method was an open door around them: one call could make any payment `COMPLETED`. We accepted it at first, and rejected it when we looked again. Now the compiler stops it, because there is no such method.

**Was the pattern worth it?** The AI is right that the `if` version is simpler for 9 transitions. We kept the pattern because of what happens when somebody forgets a rule. With `if`, a forgotten rule lets the payment through. Here it is refused. For code that moves money I prefer that.

**Wrong**
- `changeState()` without a check. Fixed in `e1f0084`.

**Unnecessary**
- The AI also said that a state can have its own behavior later. Nobody asked for that, so it is not a reason for us.
- `confirm` and `refuse` are written twice, in `SentToBillerState` and in `UnknownState`. We left it, because a shared parent class would be harder to read than four short methods.

**Risky**
- About three times more code: 71 lines became 215.
- The AI did not mention the danger of `changeState()` in its own list of what got worse. The tests did not show it either, all 56 passed. We found it by reading the code.

**It helped later:** when the biller sends the same success twice (hard case 6), `CompletedState` refuses the second one. We did not need a new check.
