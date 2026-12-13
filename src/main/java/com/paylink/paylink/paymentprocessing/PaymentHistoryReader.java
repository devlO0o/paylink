package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.contract.PaymentHistory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Gives the fraud checks the numbers they need, without showing them the payments. */
@Component
class PaymentHistoryReader implements PaymentHistory {

  private static final List<PaymentStatus> MONEY_RETURNED =
      List.of(PaymentStatus.REJECTED, PaymentStatus.FAILED, PaymentStatus.REFUNDED);

  private final PaymentRepository payments;

  PaymentHistoryReader(PaymentRepository payments) {
    this.payments = payments;
  }

  @Override
  public BigDecimal billsSince(UUID customerId, Instant since) {
    return payments.sumBills(customerId, since, MONEY_RETURNED);
  }

  @Override
  public int attemptsSince(UUID customerId, Instant since) {
    return payments.countByCustomerIdAndCreatedAtGreaterThanEqual(customerId, since);
  }
}
