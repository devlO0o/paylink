package com.paylink.paylink.feesandcommissions;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The fee rules of AC-29-B and AC-29-C, and the agent's share of AC-06-D. */
class FeeStrategyTest {

  private static final Instant START = Instant.parse("2026-12-14T00:00:00Z");
  private static final Instant END = Instant.parse("2026-12-20T00:00:00Z");

  private final CommissionPolicy commissions = new CommissionPolicy(money("0.40"));

  private static BigDecimal money(String value) {
    return new BigDecimal(value);
  }

  @ParameterizedTest
  @CsvSource({"5.00", "350.00", "10000.00"})
  void fixedFeeIsTheSameForEveryAmount(String amount) {
    assertThat(new FixedFeeStrategy(money("2.50")).calculate(money(amount)))
        .isEqualByComparingTo("2.50");
  }

  @ParameterizedTest
  @CsvSource({
      "50.00, 1.00", // 0.75 is under the minimum (AC-14-B)
      "66.67, 1.00", // 1.00005 rounds to the minimum
      "67.00, 1.01", // 1.005 rounds half up
      "100.00, 1.50",
      "101.00, 1.52", // 1.515 rounds half up
      "10000.00, 150.00"})
  void percentageFeeRoundsHalfUpAndHasMinimum(String amount, String fee) {
    assertThat(new PercentageFeeStrategy(money("1.50"), money("1.00")).calculate(money(amount)))
        .isEqualTo(money(fee));
  }

  @ParameterizedTest
  @CsvSource({"5.00, 2.00", "200.00, 2.00", "200.01, 4.00", "10000.00, 4.00"})
  void tieredFeeChangesAboveTheThreshold(String amount, String fee) {
    FeeStrategy internet = new TieredFeeStrategy(money("200.00"), money("2.00"), money("4.00"));

    assertThat(internet.calculate(money(amount))).isEqualByComparingTo(fee);
  }

  @ParameterizedTest
  @CsvSource({
      "2026-12-13T23:59:59Z, 2.50", // not started
      "2026-12-14T00:00:00Z, 0.00", // the start is inside
      "2026-12-19T23:59:59Z, 0.00",
      "2026-12-20T00:00:00Z, 2.50"}) // the end is outside
  void promotionIsFreeOnlyInsideItsWindow(String now, String fee) {
    FeeStrategy promotion = new PromotionFeeStrategy(new FixedFeeStrategy(money("2.50")), START,
        END, Clock.fixed(Instant.parse(now), ZoneOffset.UTC));

    assertThat(promotion.calculate(money("350.00"))).isEqualByComparingTo(fee);
  }

  @ParameterizedTest
  @CsvSource({"2.50, 1.00", "1.00, 0.40", "1.01, 0.40", "1.52, 0.61", "0.00, 0.00"})
  void agentGetsFortyPercentOfTheFee(String fee, String commission) {
    assertThat(commissions.commissionFor(money(fee))).isEqualTo(money(commission));
  }

  @Test
  void commissionNeverHasMoreThanTwoDecimals() {
    assertThat(commissions.commissionFor(money("1.13")).scale()).isEqualTo(2);
  }
}
