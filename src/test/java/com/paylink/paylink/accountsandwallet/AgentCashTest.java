package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

/** Agents turn cash into wallet money inside their allowance (FR-06, FR-07). */
class AgentCashTest extends ApiTestSupport {

  @Autowired
  private AuditRecordRepository auditRecords;

  private MockHttpSession admin;
  private MockHttpSession agent;
  private String agentId;
  private String phone;
  private MockHttpSession customer;
  private String walletId;

  @BeforeEach
  void agentWithAllowanceAndCustomer() throws Exception {
    admin = login(AdminBootstrap.LOGIN, ADMIN_PASSWORD);
    agent = newAgent();
    agentId = read(getAs("/api/agent/me", agent).andReturn(), "$.id");
    addAllowance("1000.00").andExpect(status().isOk());
    phone = registerCustomer();
    customer = login(phone, PASSWORD);
    walletId = walletIdOf(customer);
  }

  private MockHttpSession newAgent() throws Exception {
    String login = "agent" + UUID.randomUUID().toString().substring(0, 8);
    postJson("/api/admin/agents", admin, json("shopName", "Corner Shop", "terminalId",
        "T-" + UUID.randomUUID(), "login", login, "password", PASSWORD))
        .andExpect(status().isCreated());
    return login(login, PASSWORD);
  }

  private ResultActions addAllowance(String amount) throws Exception {
    return postJson("/api/admin/agents/" + agentId + "/allowance", admin,
        "{\"amount\": " + amount + "}");
  }

  private ResultActions admin(String action) throws Exception {
    return postJson("/api/admin/agents/" + agentId + "/" + action, admin, "");
  }

  private ResultActions submit(String amount) throws Exception {
    return postJson("/api/agent/deposits", agent,
        "{\"phone\": \"" + phone + "\", \"amount\": " + amount + "}");
  }

  private String submitted(String amount) throws Exception {
    return read(submit(amount).andExpect(status().isCreated()).andReturn(), "$.reference");
  }

  private ResultActions confirm(MockHttpSession who, String reference) throws Exception {
    return postJson("/api/agent/deposits/" + reference + "/confirm", who, "");
  }

  private ResultActions cancel(String reference) throws Exception {
    return postJson("/api/agent/deposits/" + reference + "/cancel", agent, "");
  }

  private void expectMoney(double balance, double allowance) throws Exception {
    getAs("/api/wallets/" + walletId + "/balance", customer)
        .andExpect(jsonPath("$.available").value(balance));
    getAs("/api/agent/me", agent).andExpect(jsonPath("$.allowance").value(allowance));
  }

  private List<String> auditOfAgent(String action) {
    return auditRecords.findByEntityId(agentId).stream()
        .filter(r -> r.getAction().equals(action)).map(AuditRecord::getReason).toList();
  }

  @Test
  void submittedDepositIsPendingAndMovesNoMoney() throws Exception {
    submit("300.00").andExpect(status().isCreated())
        .andExpect(jsonPath("$.reference").isNotEmpty())
        .andExpect(jsonPath("$.amount").value(300.0))
        .andExpect(jsonPath("$.status").value("PENDING"));

    expectMoney(0.0, 1000.0);
  }

  @Test
  void confirmedDepositUsesTheAllowanceAndCreditsOnce() throws Exception {
    String reference = submitted("300.00");

    confirm(agent, reference).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCESSFUL"));
    confirm(agent, reference).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SUCCESSFUL"));

    expectMoney(300.0, 700.0);
    getAs("/api/wallets/" + walletId + "/history", customer)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.items[0].type").value("TOP_UP"))
        .andExpect(jsonPath("$.items[0].reason")
            .value("AGENT_CASH " + reference + " by agent " + agentId));
  }

  @Test
  void twoConfirmationsAtTheSameMomentCreditOnce() throws Exception {
    String reference = submitted("300.00");
    Callable<Integer> confirmation =
        () -> confirm(agent, reference).andReturn().getResponse().getStatus();

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      for (Future<Integer> result : pool.invokeAll(List.of(confirmation, confirmation))) {
        assertThat(result.get()).isEqualTo(200);
      }
    }

    expectMoney(300.0, 700.0);
  }

  @Test
  void twoDepositsAtTheSameMomentCannotPassTheAllowance() throws Exception {
    String first = submitted("600.00");
    String second = submitted("600.00");

    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
      List<Callable<Integer>> both = List.of(
          () -> confirm(agent, first).andReturn().getResponse().getStatus(),
          () -> confirm(agent, second).andReturn().getResponse().getStatus());
      assertThat(pool.invokeAll(both)).extracting(Future::get)
          .containsExactlyInAnyOrder(200, 422);
    }

    expectMoney(600.0, 400.0);
  }

  @Test
  void depositAboveTheAllowanceIsRefusedAlreadyWhenSubmitted() throws Exception {
    submit("1000.01").andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("ALLOWANCE_EXCEEDED"));
    submit("1000.00").andExpect(status().isCreated());
  }

  @Test
  void suspendedAgentCannotSubmitOrConfirmButCanCancel() throws Exception {
    String reference = submitted("300.00");
    admin("suspend").andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

    submit("10.00").andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("AGENT_SUSPENDED"));
    confirm(agent, reference).andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("AGENT_SUSPENDED"));
    expectMoney(0.0, 1000.0);
    assertThat(auditOfAgent("REFUSE_DEPOSIT"))
        .containsExactly(reference + ": AGENT_SUSPENDED");

    cancel(reference).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
    admin("activate").andExpect(jsonPath("$.active").value(true));
    submit("10.00").andExpect(status().isCreated());
  }

  @Test
  void frozenWalletTakesNoDeposit() throws Exception {
    String reference = submitted("300.00");
    postJson("/api/restrictions", admin, json("phone", phone, "reason", "court order",
        "caseReference", "C-1")).andExpect(status().isCreated());

    submit("10.00").andExpect(jsonPath("$.code").value("WALLET_RESTRICTED"));
    confirm(agent, reference).andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("WALLET_RESTRICTED"));

    expectMoney(0.0, 1000.0);
  }

  @Test
  void cancelledDepositCannotBeConfirmedAndTheOtherWayRound() throws Exception {
    String cancelled = submitted("300.00");
    cancel(cancelled).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
    cancel(cancelled).andExpect(status().isOk());
    confirm(agent, cancelled).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DEPOSIT_ALREADY_CLOSED"));
    expectMoney(0.0, 1000.0);

    String confirmed = submitted("300.00");
    confirm(agent, confirmed).andExpect(status().isOk());
    cancel(confirmed).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DEPOSIT_ALREADY_CLOSED"));
    expectMoney(300.0, 700.0);
  }

  @Test
  void anotherAgentCannotConfirmTheDeposit() throws Exception {
    confirm(newAgent(), submitted("300.00")).andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("DEPOSIT_NOT_FOUND"));
    confirm(agent, "D-unknown").andExpect(status().isNotFound());
    assertThat(auditOfAgent("REFUSE_DEPOSIT")).containsExactly("DEPOSIT_NOT_FOUND");
    expectMoney(0.0, 1000.0);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-5", "1.001", "null", "1e17"})
  void wrongAmountsAreRefused(String amount) throws Exception {
    submit(amount).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
    addAllowance(amount).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
  }

  @Test
  void unknownCustomerOrAgentIsNotFound() throws Exception {
    phone = "01099999999";
    submit("10.00").andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    agentId = UUID.randomUUID().toString();
    addAllowance("10.00").andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("AGENT_NOT_FOUND"));
  }

  @Test
  void adminActionsAreListedAndAudited() throws Exception {
    addAllowance("500.50").andExpect(jsonPath("$.allowance").value(1500.5));
    admin("suspend");
    admin("suspend"); // a repeat changes nothing

    getAs("/api/admin/agents", admin).andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == '" + agentId + "')].active").value(false));
    assertThat(auditRecords.findByEntityId(agentId))
        .filteredOn(r -> r.getAction().equals("ADD_ALLOWANCE"))
        .extracting(AuditRecord::getAmount)
        .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .containsExactlyInAnyOrder(new BigDecimal("1000"), new BigDecimal("500.5"));
    assertThat(auditOfAgent("SUSPEND_AGENT")).hasSize(1);
  }

  @Test
  void onlyAgentsDepositAndOnlyAdminsManageAgents() throws Exception {
    postJson("/api/agent/deposits", customer, json("phone", phone, "amount", 10))
        .andExpect(status().isForbidden());
    getAs("/api/agent/me", admin).andExpect(status().isForbidden());
    getAs("/api/admin/agents", agent).andExpect(status().isForbidden());
    postJson("/api/admin/agents/" + agentId + "/allowance", agent, json("amount", 10))
        .andExpect(status().isForbidden());
  }
}
