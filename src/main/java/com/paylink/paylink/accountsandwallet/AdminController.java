package com.paylink.paylink.accountsandwallet;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Admin only: staff and agent logins, verification upgrade decisions. */
@RestController
@RequestMapping("/api/admin")
class AdminController {

  private final AccountService accounts;

  AdminController(AccountService accounts) {
    this.accounts = accounts;
  }

  record StaffRequest(String login, String password, String role) {
  }

  record AgentRequest(String shopName, String terminalId, String login, String password) {
  }

  record UserView(UUID userId, String login, Role role) {
  }

  record RejectRequest(String reason) {
  }

  record UpgradeView(UUID id, UUID customerId, String nationalId, UpgradeStatus status,
      Instant createdAt, String decidedBy, String decisionReason, Instant decidedAt) {
  }

  @PostMapping("/users")
  @ResponseStatus(HttpStatus.CREATED)
  UserView createStaff(@RequestBody StaffRequest body) {
    return view(accounts.createStaff(body.login(), body.password(), body.role()));
  }

  @PostMapping("/agents")
  @ResponseStatus(HttpStatus.CREATED)
  UserView createAgent(@RequestBody AgentRequest body) {
    return view(accounts.createAgentLogin(body.shopName(), body.terminalId(), body.login(),
        body.password()));
  }

  @GetMapping("/upgrade-requests")
  List<UpgradeView> upgradeRequests(@RequestParam(defaultValue = "PENDING") UpgradeStatus status) {
    return accounts.upgradeRequests(status).stream().map(AdminController::view).toList();
  }

  @PostMapping("/upgrade-requests/{id}/approve")
  UpgradeView approve(@PathVariable UUID id) {
    return view(accounts.decideUpgrade(id, true, null));
  }

  @PostMapping("/upgrade-requests/{id}/reject")
  UpgradeView reject(@PathVariable UUID id, @RequestBody RejectRequest body) {
    return view(accounts.decideUpgrade(id, false, body.reason()));
  }

  private static UserView view(UserAccount user) {
    return new UserView(user.getId(), user.getLogin(), user.getRole());
  }

  private static UpgradeView view(UpgradeRequest r) {
    return new UpgradeView(r.getId(), r.getCustomerId(), r.getNationalId(), r.getStatus(),
        r.getCreatedAt(), r.getDecidedBy(), r.getDecisionReason(), r.getDecidedAt());
  }
}
