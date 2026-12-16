package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** The money of one day. Total is the bills with their fees, and fees include the commissions. */
public record DailyTotals(LocalDate date, long completedPayments, BigDecimal total,
    BigDecimal fees, BigDecimal commissions, List<BillerFailures> failures) {

  /** Payments that one biller refused. No biller id means the catalog does not find the service. */
  public record BillerFailures(UUID billerId, long failed) {
  }
}
