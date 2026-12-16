# Command: asking the biller again

- **Folder:** `src/main/java/com/paylink/paylink/paymentprocessing`
- **Commits:** `1de2cba` (failing tests), `1f836a5` (simple code), `db2f7e6` (refactoring)
- **AI:** Claude Code, Claude Opus 5.5

## The problem

When the biller does not answer in 10 seconds, the payment becomes `UNKNOWN` and the customer's money stays held (hard case 2). We must ask the biller again after 1, 5 and 15 minutes, and then stop. We only ask, we never pay again.

Two different things are mixed here: **when** to try and how many times, and **what** one try does.

## The code before

In the simple version (`1f836a5`) the scheduler did both. It planned the times and it also knew how to talk to the biller:

```java
private void ask(Payment payment) {
  // saved before asking, so a crash or an error here never asks twice for the same time
  planNextRetry(payment.getId());
  BillerResponse answer = billers.query(payment.getServiceId(), payment.getReference());
  if (answer.result() == BillerResult.CONFIRMED || answer.result() == BillerResult.REFUSED) {
    handle(payment, answer);
  }
}
```

After the third try nothing happened. You could only see it because `next_retry_at` became empty.

## The prompt and the answer

```
2.4 is committed. before step 2.5 refactor the retry code to the command pattern
like the class diagram in 08-retries.mmd

- the behavior stays the same and dont touch the tests
- only our payment retries, the sms retries are my teammate's
- in the end tell me what got better and what got worse

run verify then stop. dont commit
```

The AI moved one try into a command object and left the times in the scheduler. No test changed and all of them passed. It said itself that with one kind of retry the simple version was enough.

## The final code

```java
interface RetryableCommand {
  boolean execute();      // true means finished, so no other try is needed
  int attempt();          // the first one is 1
  void onExhausted();     // called when the last try did not finish it
}
```

```java
record RequeryPaymentCommand(Payment payment, int attempt, BillerGateway billers,
    PaymentService service) implements RetryableCommand {

  @Override
  public boolean execute() {
    BillerResponse answer = billers.query(payment.getServiceId(), payment.getReference());
    if (answer.result() != BillerResult.CONFIRMED && answer.result() != BillerResult.REFUSED) {
      return false;
    }
    // the same way as a late result, so the money can only move once
    service.lateResult(new BillerResultReceived(payment.getReference(), answer));
    return true;
  }
  ...
}
```

The scheduler runs a command without knowing what is inside:

```java
private void run(RetryableCommand command) {
  boolean finished = false;
  try {
    finished = command.execute();
  } finally {
    // in finally, because an error on the last try also means that no try is left
    if (!finished && command.attempt() == policy.maxAttempts()) {
      command.onExhausted();
    }
  }
}
```

## Critique

**My main point:** we have only one command. Today the simple version was enough, and I say that openly. We kept the pattern because it separates when to try from what to do, and because a second kind of retry would need only a new command.

**Better**
- Each class has one job: `RetryScheduler` knows when, `RequeryPaymentCommand` knows what, `RetryPolicy` has the times.
- Giving up is now visible in `onExhausted()`, and it is written in the log.

**Wrong**
- Nothing was wrong in the behavior. The same 10 retry tests passed before and after.

**Unnecessary**
- 166 lines in 4 files instead of 107 in 2. To follow one retry you now read three classes.

**Risky**
- The scheduler is only partly general. `run()` takes any command, but the code that finds the due payments still knows about payments. A second kind of retry also needs its own search.
- If the app is down for a long time, all the missed times are due when it starts again. It asks the biller up to three times in a few seconds. This is safe, because we only ask.

**Different from our Phase 1 diagram**
- There is no `schedule()`. A list of commands in memory is lost when the app restarts, so the waiting list is the `next_retry_at` column in the database. The command is created only when its time comes.
- There is no `SendNotificationCommand`. The SMS retries have their own job in the notifications module.
