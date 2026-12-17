package com.paylink.paylink.billerintegration;

import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Queues NetCo payments for the daily CSV batch.
 *
 * <p>A successful insert is not a biller confirmation. Returning TIMEOUT deliberately moves the
 * payment to UNKNOWN while its wallet hold remains in place. The next-day result file resolves it.
 */
@Component
class NetCoAdapter implements BillerAdapter {

  static final String KEY = "NETCO";
  private static final BillerResponse PENDING =
      new BillerResponse(BillerResult.TIMEOUT, null, null);

  private final JdbcTemplate jdbc;

  NetCoAdapter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public BillerResponse pay(String reference, Map<String, String> inputValues,
      BigDecimal amount) {
    String account = inputValues == null ? null : inputValues.get("accountNumber");
    if (account == null || !account.matches("[0-9]{6,20}")) {
      return new BillerResponse(BillerResult.REFUSED, null, "invalid NetCo account number");
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      return new BillerResponse(BillerResult.REFUSED, null, "invalid payment amount");
    }

    // The unique reference makes a retried request safe: it cannot create a second queue item.
    jdbc.update("""
        INSERT INTO netco_payment_queue
          (reference, account_number, bill_amount, queued_at)
        VALUES (?, ?, ?, now())
        ON CONFLICT (reference) DO NOTHING
        """, reference, account, amount);

    // A reused reference with different payment data is not silently accepted.
    Integer matching = jdbc.queryForObject("""
        SELECT count(*) FROM netco_payment_queue
        WHERE reference = ? AND account_number = ? AND bill_amount = ?
        """, Integer.class, reference, account, amount);
    if (matching == null || matching != 1) {
      return new BillerResponse(BillerResult.REFUSED, null,
          "NetCo payment reference was already used with different data");
    }

    // The batch result file, not this queue acknowledgment, is the final provider answer.
    return PENDING;
  }

  @Override
  public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
    return Optional.empty();
  }

  @Override
  public BillerResponse query(String reference) {
    // NetCo has no live status endpoint. Do not infer failure from a missing result file.
    return PENDING;
  }
}
