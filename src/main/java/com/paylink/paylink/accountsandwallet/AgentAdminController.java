package com.paylink.paylink.accountsandwallet;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin only: status and cash allowance of the agents (UC-21). */
@RestController
@RequestMapping("/api/admin/agents")
class AgentAdminController {

  private final AgentCashService service;

  AgentAdminController(AgentCashService service) {
    this.service = service;
  }

  record AllowanceRequest(BigDecimal amount) {
  }

  @GetMapping
  List<AgentView> agents() {
    return service.agents().stream().map(AgentView::of).toList();
  }

  @PostMapping("/{id}/allowance")
  AgentView addAllowance(@PathVariable UUID id, @RequestBody AllowanceRequest body) {
    return AgentView.of(service.addAllowance(id, body.amount()));
  }

  @PostMapping("/{id}/suspend")
  AgentView suspend(@PathVariable UUID id) {
    return AgentView.of(service.setActive(id, false));
  }

  @PostMapping("/{id}/activate")
  AgentView activate(@PathVariable UUID id) {
    return AgentView.of(service.setActive(id, true));
  }
}
