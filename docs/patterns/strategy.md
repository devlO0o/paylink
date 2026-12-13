# Strategy: service fees

- **Folder:** `src/main/java/com/paylink/paylink/feesandcommissions`
- **Commits:** `46f9419` (failing tests), `794c84a` (code), `ec28fa9` (refactoring)
- **AI:** Claude Code, Claude Opus 5.5

## The problem

The fee depends on the kind of bill: fixed for electricity and water, a percentage with a minimum for mobile, two steps for internet. A promotion makes any of them free for a while, and an admin can change the numbers. One method with an `if` for each case would grow with every new rule, and a promotion would need a copy of the check in each branch.

## The code before

In the first version (`794c84a`) the strategies existed, but `FeeService` still knew the numbers of every type:

```java
FeeValues values = rule.getValues();
FeeStrategy strategy = switch (rule.getType()) {
  case FIXED -> new FixedFeeStrategy(values.fixedFee());
  case PERCENTAGE -> new PercentageFeeStrategy(values.percent(), values.minFee());
  case TIERED -> new TieredFeeStrategy(values.threshold(), values.lowFee(), values.highFee());
};
```

`FeeAdminService` had a second long `switch` over the same numbers to check them, and the rule for a valid amount was written twice.

## The prompt and the answer

There was no separate refactoring prompt. I answered the AI's questions about the rules, approved a written design that named this pattern, and asked for test, code and refactoring as separate commits. My approval was: "Approve, start coding".

The AI's refactoring moved both `switch` blocks into `FeeValues`, next to the numbers, and made one shared `Money.isValid`.

## The final code

```java
interface FeeStrategy {
  BigDecimal calculate(BigDecimal amount);
}

record TieredFeeStrategy(BigDecimal threshold, BigDecimal lowFee, BigDecimal highFee)
    implements FeeStrategy {
  public BigDecimal calculate(BigDecimal amount) {
    return amount.compareTo(threshold) <= 0 ? lowFee : highFee;
  }
}
```

A promotion is a strategy that wraps another one, so it works with every type:

```java
record PromotionFeeStrategy(FeeStrategy regular, Instant startsAt, Instant endsAt, Clock clock)
    implements FeeStrategy {
  public BigDecimal calculate(BigDecimal amount) {
    Instant now = clock.instant();
    boolean running = !now.isBefore(startsAt) && now.isBefore(endsAt);
    return running ? BigDecimal.ZERO : regular.calculate(amount);
  }
}
```

## Critique

**My main point:** the biggest problem was the 40% agent commission. The AI wrote it as a fixed number in the code, but the brief wants business numbers in configuration. We fixed it later the same day, in `ba3f562`.

**Wrong**
- A promotion that was ended early still counted as running. Java keeps nanoseconds and Postgres microseconds, so the saved end was not equal to the time in memory. A test found it.

**Unnecessary**
- The first version checked the same numbers in two places. The refactoring removed that.

**Risky**
- A `switch` over the type still exists, now in `FeeValues`. A new type means a new strategy, a new case and a migration. The compiler reports a missing case, so it cannot be forgotten, but it is not "just add a class".
- `FeeValues` has six numbers and most are empty for any one type. The database and `fit()` check that the right ones are set. Without those checks a wrong rule would fail during a payment.
