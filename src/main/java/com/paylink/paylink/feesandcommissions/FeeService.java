package com.paylink.paylink.feesandcommissions;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.Money;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Picks the fee strategy of a service by its category, and wraps it in its promotions. */
@Service
class FeeService implements FeeCalculator {

  private final ServiceCatalog catalog;
  private final FeeRuleRepository rules;
  private final PromotionRepository promotions;
  private final CommissionPolicy commissions;
  private final Clock clock;

  // shortcut: @Lazy lets the app start without the biller catalog, remove when it is on main
  FeeService(@Lazy ServiceCatalog catalog, FeeRuleRepository rules,
      PromotionRepository promotions, CommissionPolicy commissions, Clock clock) {
    this.catalog = catalog;
    this.rules = rules;
    this.promotions = promotions;
    this.commissions = commissions;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public BigDecimal calculate(UUID serviceId, BigDecimal billAmount) {
    ServiceInfo service = catalog.find(serviceId).orElseThrow(
        () -> new WalletException(ErrorCode.SERVICE_NOT_FOUND, "service not found"));
    FeeRule rule = rules.findById(service.category()).orElseThrow();
    FeeStrategy strategy = rule.getValues().strategy(rule.getType());
    for (Promotion promotion
        : promotions.findByBillerIdAndEndsAtAfter(service.billerId(), clock.instant())) {
      strategy = new PromotionFeeStrategy(strategy, promotion.getStartsAt(),
          promotion.getEndsAt(), clock);
    }
    return strategy.calculate(billAmount);
  }

  @Override
  public BigDecimal commission(BigDecimal fee) {
    return commissions.commissionFor(fee);
  }

  FeeQuote quote(UUID serviceId, BigDecimal amount) {
    if (!Money.isValid(amount) || amount.signum() == 0) {
      throw new WalletException(ErrorCode.INVALID_AMOUNT,
          "amount must be positive with at most 2 decimals");
    }
    BigDecimal fee = calculate(serviceId, amount);
    return new FeeQuote(amount, fee, amount.add(fee));
  }
}
