package com.paylink.paylink.feesandcommissions;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** An admin's changes to fee rules and promotions (FR-29). Each change is audited. */
@Service
class FeeAdminService {

  private final FeeRuleRepository rules;
  private final PromotionRepository promotions;
  private final AuditLog audit;
  private final Clock clock;

  FeeAdminService(FeeRuleRepository rules, PromotionRepository promotions, AuditLog audit,
      Clock clock) {
    this.rules = rules;
    this.promotions = promotions;
    this.audit = audit;
    this.clock = clock;
  }

  List<FeeRule> rules() {
    return rules.findAll(Sort.by("category"));
  }

  /** Applies to the next payments; a saved payment keeps its own fee. */
  @Transactional
  FeeRule changeRule(BillerCategory category, FeeValues values) {
    FeeRule rule = rules.findById(category).orElseThrow();
    boolean valid = switch (rule.getType()) {
      case FIXED -> isFee(values.fixedFee()) && values.percent() == null
          && values.minFee() == null && values.threshold() == null && values.lowFee() == null
          && values.highFee() == null;
      case PERCENTAGE -> isFee(values.percent())
          && values.percent().compareTo(new BigDecimal("100")) <= 0 && isFee(values.minFee())
          && values.fixedFee() == null && values.threshold() == null && values.lowFee() == null
          && values.highFee() == null;
      case TIERED -> isFee(values.threshold()) && isFee(values.lowFee())
          && isFee(values.highFee()) && values.fixedFee() == null && values.percent() == null
          && values.minFee() == null;
    };
    if (!valid) {
      String expected = switch (rule.getType()) {
        case FIXED -> "send only fixedFee, 0 or more with at most 2 decimals";
        case PERCENTAGE -> "send only percent (0 to 100) and minFee, with at most 2 decimals";
        case TIERED -> "send only threshold, lowFee and highFee, 0 or more with at most 2 decimals";
      };
      throw new WalletException(ErrorCode.INVALID_FEE_RULE, expected);
    }
    String change = rule.getValues() + " -> " + values;
    rule.setValues(values);
    audit.record(Actors.current(), "CHANGE_FEE_RULE", "FEE_RULE", category.name(), change, null,
        "SUCCESS");
    return rule;
  }

  List<Promotion> promotions() {
    return promotions.findAllByOrderByStartsAtDesc();
  }

  @Transactional
  Promotion createPromotion(UUID billerId, Instant startsAt, Instant endsAt) {
    Instant now = clock.instant();
    if (billerId == null || startsAt == null || endsAt == null || !endsAt.isAfter(startsAt)
        || !endsAt.isAfter(now)) {
      throw new WalletException(ErrorCode.INVALID_PROMOTION,
          "send billerId, startsAt and endsAt; the end must be after the start and in the future");
    }
    if (promotions.overlaps(billerId, startsAt, endsAt)) {
      throw new WalletException(ErrorCode.PROMOTION_OVERLAP,
          "the biller already has a promotion in these dates");
    }
    Promotion promotion = promotions.save(new Promotion(billerId, startsAt, endsAt, now));
    audit.record(Actors.current(), "CREATE_PROMOTION", "PROMOTION", promotion.getId().toString(),
        "biller " + billerId + ", " + startsAt + " to " + endsAt, null, "SUCCESS");
    return promotion;
  }

  /** Ends a promotion early. One that is already over stays unchanged. */
  @Transactional
  Promotion endPromotion(UUID id) {
    Promotion promotion = promotions.findById(id).orElseThrow(
        () -> new WalletException(ErrorCode.PROMOTION_NOT_FOUND, "promotion not found"));
    Instant now = clock.instant();
    boolean cancelled = promotion.getEndsAt().equals(promotion.getStartsAt());
    if (cancelled || !promotion.getEndsAt().isAfter(now)) {
      return promotion;
    }
    promotion.end(now);
    audit.record(Actors.current(), "END_PROMOTION", "PROMOTION", id.toString(),
        "biller " + promotion.getBillerId(), null, "SUCCESS");
    return promotion;
  }

  private static boolean isFee(BigDecimal value) {
    return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= 2
        && value.precision() - value.scale() <= 17;
  }
}
