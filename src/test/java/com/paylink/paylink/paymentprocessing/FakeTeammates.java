package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.FraudChain;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentInputValidator;
import com.paylink.paylink.contract.WalletLookup;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;

/** Simple fakes for the parts our teammates did not finish yet. Each test sets the answers. */
@Primary // wins over the real classes once they are in main
class FakeTeammates implements WalletLookup, FeeCalculator, FraudChain, BillerGateway,
    PaymentInputValidator {

  private final JdbcTemplate jdbc;

  Supplier<BigDecimal> fee;
  FraudResult fraudResult;
  Supplier<BillerResponse> billerAnswer;
  final AtomicInteger billerCalls = new AtomicInteger();
  Supplier<BillerResponse> queryAnswer;
  final List<String> queries = new CopyOnWriteArrayList<>();
  boolean smsIsDown;

  FakeTeammates(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  void reset() {
    fee = () -> new BigDecimal("2.50");
    fraudResult = new FraudResult(true, null);
    billerAnswer = () -> new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    billerCalls.set(0);
    queryAnswer = () -> new BillerResponse(BillerResult.TIMEOUT, null, null);
    queries.clear();
    smsIsDown = false;
  }

  @Override
  public UUID customerWallet(UUID customerId) {
    return ownerWallet("CUSTOMER", customerId);
  }

  @Override
  public UUID agentWallet(UUID agentId) {
    return ownerWallet("AGENT", agentId);
  }

  @Override
  public UUID feeIncomeWallet() {
    return jdbc.queryForObject("select id from wallet where system_code = 'FEE_INCOME'",
        UUID.class);
  }

  private UUID ownerWallet(String type, UUID ownerId) {
    List<UUID> ids = jdbc.queryForList(
        "select id from wallet where wallet_type = ? and owner_id = ?", UUID.class, type, ownerId);
    if (ids.isEmpty()) {
      throw new WalletException(ErrorCode.WALLET_NOT_FOUND, "wallet not found");
    }
    return ids.getFirst();
  }

  @Override
  public BigDecimal calculate(UUID serviceId, BigDecimal billAmount) {
    return fee.get();
  }

  @Override
  public BigDecimal commission(BigDecimal fee) {
    return fee.multiply(new BigDecimal("0.40")).setScale(2);
  }

  @Override
  public FraudResult check(UUID customerId, UUID walletId, BigDecimal billAmount,
      BigDecimal totalAmount) {
    return fraudResult;
  }

  @Override
  public BillerResponse pay(UUID serviceId, String reference, Map<String, String> inputValues,
      BigDecimal amount) {
    billerCalls.incrementAndGet();
    return billerAnswer.get();
  }

  @Override
  public BillerResponse query(UUID serviceId, String reference) {
    queries.add(reference);
    return queryAnswer.get();
  }

  /** Accepts everything, so the tests can pay for any service. InputCheckTest has the real one. */
  @Override
  public void validate(UUID serviceId, Map<String, String> inputValues, BigDecimal amount) {
  }

  @Override
  public void validateInputs(UUID serviceId, Map<String, String> inputValues) {
  }

  @EventListener
  void sendSms(PaymentCompleted event) {
    if (smsIsDown) {
      throw new IllegalStateException("SMS provider is down");
    }
  }
}
