package com.paylink.paylink.accountsandwallet;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin freeze (FR-09) and Support block (AC-09-C), by customer phone. Returns no money data.
 */
@RestController
@RequestMapping("/api/restrictions")
class RestrictionController {

  private final AccountService accounts;

  RestrictionController(AccountService accounts) {
    this.accounts = accounts;
  }

  record RestrictRequest(String phone, String reason, String caseReference, Instant endsAt) {
  }

  record RestrictionView(UUID id, RestrictionReason kind, String reason, String caseReference,
      Instant startsAt, Instant endsAt, String createdBy) {
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  RestrictionView restrict(@AuthenticationPrincipal UserPrincipal user,
      @RequestBody RestrictRequest body) {
    return view(accounts.restrict(user.role(), body.phone(), body.reason(), body.caseReference(),
        body.endsAt()));
  }

  @GetMapping
  List<RestrictionView> active(@RequestParam String walletOf) {
    return accounts.activeRestrictions(walletOf).stream().map(RestrictionController::view)
        .toList();
  }

  @PostMapping("/{id}/lift")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void lift(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID id) {
    accounts.liftRestriction(user.role(), id);
  }

  private static RestrictionView view(WalletRestriction r) {
    return new RestrictionView(r.getId(), r.getReason(), r.getNote(), r.getCaseReference(),
        r.getStartsAt(), r.getEndsAt(), r.getCreatedBy());
  }
}
