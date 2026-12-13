package com.paylink.paylink.accountsandwallet;

import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Agents only: cash deposits for customers (FR-06). */
@RestController
@RequestMapping("/api/agent")
class AgentCashController {

  private final AgentCashService service;

  AgentCashController(AgentCashService service) {
    this.service = service;
  }

  record DepositRequest(String phone, BigDecimal amount) {
  }

  record DepositView(String reference, BigDecimal amount, DepositStatus status,
      Instant createdAt) {
  }

  @GetMapping("/me")
  AgentView me(@AuthenticationPrincipal UserPrincipal user) {
    return AgentView.of(service.agent(user.agentId()));
  }

  @PostMapping("/deposits")
  @ResponseStatus(HttpStatus.CREATED)
  DepositView submit(@AuthenticationPrincipal UserPrincipal user,
      @RequestBody DepositRequest body) {
    return view(service.submit(user.agentId(), body.phone(), body.amount()));
  }

  @PostMapping("/deposits/{reference}/confirm")
  DepositView confirm(@AuthenticationPrincipal UserPrincipal user,
      @PathVariable String reference) {
    return view(service.confirm(user.agentId(), reference));
  }

  @PostMapping("/deposits/{reference}/cancel")
  DepositView cancel(@AuthenticationPrincipal UserPrincipal user,
      @PathVariable String reference) {
    return view(service.cancel(user.agentId(), reference));
  }

  private static DepositView view(CashDeposit deposit) {
    return new DepositView(deposit.getReference(), deposit.getAmount(), deposit.getStatus(),
        deposit.getCreatedAt());
  }
}
