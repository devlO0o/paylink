package com.paylink.paylink.feesandcommissions;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.paylink.paylink.contract.BillerCategory;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin only: fee rules and promotions (FR-29). */
@RestController
@RequestMapping("/api/admin")
class FeeAdminController {

  private final FeeAdminService fees;

  FeeAdminController(FeeAdminService fees) {
    this.fees = fees;
  }

  record FeeRuleView(BillerCategory category, FeeType type,
      @JsonUnwrapped @JsonInclude(JsonInclude.Include.NON_NULL) FeeValues values) {
  }

  record PromotionRequest(UUID billerId, Instant startsAt, Instant endsAt) {
  }

  record PromotionView(UUID id, UUID billerId, Instant startsAt, Instant endsAt) {
  }

  @GetMapping("/fees")
  List<FeeRuleView> rules() {
    return fees.rules().stream().map(FeeAdminController::view).toList();
  }

  @PutMapping("/fees/{category}")
  FeeRuleView changeRule(@PathVariable BillerCategory category, @RequestBody FeeValues body) {
    return view(fees.changeRule(category, body));
  }

  @GetMapping("/promotions")
  List<PromotionView> promotions() {
    return fees.promotions().stream().map(FeeAdminController::view).toList();
  }

  @PostMapping("/promotions")
  @ResponseStatus(HttpStatus.CREATED)
  PromotionView createPromotion(@RequestBody PromotionRequest body) {
    return view(fees.createPromotion(body.billerId(), body.startsAt(), body.endsAt()));
  }

  @PostMapping("/promotions/{id}/end")
  PromotionView endPromotion(@PathVariable UUID id) {
    return view(fees.endPromotion(id));
  }

  private static FeeRuleView view(FeeRule rule) {
    return new FeeRuleView(rule.getCategory(), rule.getType(), rule.getValues());
  }

  private static PromotionView view(Promotion promotion) {
    return new PromotionView(promotion.getId(), promotion.getBillerId(), promotion.getStartsAt(),
        promotion.getEndsAt());
  }
}
