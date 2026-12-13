# Chain of Responsibility: fraud checks

- **Folder:** `src/main/java/com/paylink/paylink/fraudchecks`
- **Commits:** `c7ec35d` (failing tests), `71abee7` (code), `73d89e5` (refactoring)
- **AI:** Claude Code, Claude Opus 5.5

## The problem

Before any money is held, a payment must pass four rules in a fixed order: the account is not blocked, the amount is allowed, the daily limit is not passed, and there were not too many payments in the last minute. The first rule that refuses gives the reason, and the later ones must not run. Each rule needs different data, so one long method would mix all of it.

## The code before

In the first version (`71abee7`) every check had to pass the payment on by itself:

```java
Optional<Refusal> check(PaymentToCheck payment) {
  LimitValues values = limits.current().getValues();
  if (payment.billAmount().compareTo(values.minPayment()) < 0
      || payment.billAmount().compareTo(values.maxPayment()) > 0) {
    return Optional.of(new Refusal("AmountLimitCheck", "amount must be between "
        + values.minPayment() + " and " + values.maxPayment() + " EGP"));
  }
  return passOn(payment);
}
```

## The prompt and the answer

There was no separate refactoring prompt. I decided the rules, approved a written design that named this pattern, and asked for test, code and refactoring as separate commits. My approval was: "Approve, start coding".

The AI's refactoring moved the passing on into the base class and made it `final`. A check now only answers one question: is there a reason to refuse?

## The final code

```java
abstract class FraudCheckHandler {
  private FraudCheckHandler next;

  final Optional<Refusal> check(PaymentToCheck payment) {
    Optional<String> reason = refuse(payment);
    if (reason.isPresent()) {
      return Optional.of(new Refusal(getClass().getSimpleName(), reason.get()));
    }
    return next == null ? Optional.empty() : next.check(payment);
  }

  abstract Optional<String> refuse(PaymentToCheck payment);
}
```

```java
this.first = new BlockedAccountCheck(wallets);
first.setNext(new AmountLimitCheck(limits))
    .setNext(new DailyLimitCheck(wallets, history, limits, clock))
    .setNext(new VelocityCheck(wallets, history, velocity, clock));
```

## Critique

**My main point:** the biggest problem was that fraud rules could be skipped. In the first version every check had to call `passOn` itself. A check that forgot it would have skipped every rule after it, without any error. The refactoring made this impossible with the `final` method.

**Was the pattern worth it?** A plain list with a loop would do the same with less code. I still think the chain was worth it: the order is clear in one place, each rule is separate, and it is easy to add one.

**Wrong**
- The velocity numbers (5 payments, 60 seconds, 10 minutes) were constants in the code. The brief wants them in configuration. Fixed in `ba3f562`.

**Unnecessary**
- Each check wrote its own name as text. Now the class name is used.

**Risky**
- The audit log stores the class name of the rule. Renaming a class changes what the audit log says from then on.
- `VelocityCheck` does more than check: it also blocks the wallet. So the order matters, and running the chain twice for one payment is not harmless.
- Two payments at the same moment can both be refused at the daily limit. We accepted this: the limit is never passed, but a customer may have to try again.
