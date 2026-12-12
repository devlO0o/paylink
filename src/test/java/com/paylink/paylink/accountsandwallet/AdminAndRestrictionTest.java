package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;

/** NFR-06 roles, staff/agent logins, AC-02-C upgrades, FR-09 / AC-09-C restrictions. */
class AdminAndRestrictionTest extends ApiTestSupport {

  private static final String NATIONAL_ID = "29001011234567";

  @Autowired
  private WalletService walletService;

  @Autowired
  private AuditRecordRepository auditRecords;

  private MockHttpSession admin() throws Exception {
    return login(AdminBootstrap.LOGIN, ADMIN_PASSWORD);
  }

  private MockHttpSession newStaff(String role) throws Exception {
    String login = role.toLowerCase() + UUID.randomUUID().toString().substring(0, 8);
    postJson("/api/admin/users", admin(), json("login", login, "password", PASSWORD,
        "role", role)).andExpect(status().isCreated());
    return login(login, PASSWORD);
  }

  private String userIdOf(MockHttpSession session) throws Exception {
    return read(getAs("/api/auth/me", session).andReturn(), "$.userId");
  }

  @Test
  void adminEndpointsNeedTheAdminRole() throws Exception {
    mvc.perform(get("/api/admin/upgrade-requests")).andExpect(status().isUnauthorized());
    getAs("/api/admin/upgrade-requests", login(registerCustomer(), PASSWORD))
        .andExpect(status().isForbidden());
    getAs("/api/admin/upgrade-requests", newStaff("SUPPORT")).andExpect(status().isForbidden());
    getAs("/api/admin/upgrade-requests", admin()).andExpect(status().isOk());
  }

  @Test
  void adminCreatesStaffAndAgentLoginsAndIsAudited() throws Exception {
    MockHttpSession admin = admin();
    String login = "sup" + UUID.randomUUID().toString().substring(0, 8);

    String userId = read(postJson("/api/admin/users", admin,
        json("login", login, "password", PASSWORD, "role", "SUPPORT"))
        .andExpect(status().isCreated()).andReturn(), "$.userId");
    getAs("/api/auth/me", login(login, PASSWORD)).andExpect(jsonPath("$.role").value("SUPPORT"));
    postJson("/api/admin/users", admin, json("login", login, "password", PASSWORD,
        "role", "SUPPORT")).andExpect(jsonPath("$.code").value("LOGIN_ALREADY_EXISTS"));
    postJson("/api/admin/users", admin, json("login", "x" + login, "password", PASSWORD,
        "role", "CUSTOMER")).andExpect(jsonPath("$.code").value("INVALID_ROLE"));
    assertThat(auditRecords.findByEntityId(userId)).extracting(AuditRecord::getActor)
        .containsExactly("USER:" + userIdOf(admin));

    String agentLogin = "agent" + UUID.randomUUID().toString().substring(0, 8);
    postJson("/api/admin/agents", admin, json("shopName", "Corner Shop", "terminalId",
        "T-" + UUID.randomUUID(), "login", agentLogin, "password", PASSWORD))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("AGENT"));
    getAs("/api/auth/me", login(agentLogin, PASSWORD)).andExpect(jsonPath("$.role")
        .value("AGENT"));
  }

  @Test
  void approvedUpgradeMakesTheCustomerVerified() throws Exception {
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    String requestId = read(postJson("/api/customers/me/upgrade-requests", customer,
        json("nationalId", NATIONAL_ID)).andExpect(status().isCreated()).andReturn(), "$.id");
    postJson("/api/customers/me/upgrade-requests", customer, json("nationalId", NATIONAL_ID))
        .andExpect(jsonPath("$.code").value("UPGRADE_ALREADY_PENDING"));

    postJson("/api/admin/upgrade-requests/" + requestId + "/approve", admin(), "")
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));

    getAs("/api/customers/me", customer).andExpect(jsonPath("$.level").value("VERIFIED"));
    postJson("/api/customers/me/upgrade-requests", customer, json("nationalId", NATIONAL_ID))
        .andExpect(jsonPath("$.code").value("ALREADY_VERIFIED"));
  }

  @Test
  void rejectedUpgradeNeedsReasonAndLeavesBasic() throws Exception {
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    postJson("/api/customers/me/upgrade-requests", customer, json("nationalId", "123"))
        .andExpect(jsonPath("$.code").value("INVALID_NATIONAL_ID"));
    String requestId = read(postJson("/api/customers/me/upgrade-requests", customer,
        json("nationalId", NATIONAL_ID)).andReturn(), "$.id");
    MockHttpSession admin = admin();

    postJson("/api/admin/upgrade-requests/" + requestId + "/reject", admin, json("reason", ""))
        .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
    postJson("/api/admin/upgrade-requests/" + requestId + "/reject", admin,
        json("reason", "ID does not match")).andExpect(jsonPath("$.status").value("REJECTED"));
    postJson("/api/admin/upgrade-requests/" + requestId + "/approve", admin, "")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("UPGRADE_ALREADY_DECIDED"));

    getAs("/api/customers/me", customer).andExpect(jsonPath("$.level").value("BASIC"));
  }

  @Test
  void adminFreezeStopsHoldsAndIsAudited() throws Exception {
    String phone = registerCustomer();
    MockHttpSession customer = login(phone, PASSWORD);
    String walletId = walletIdOf(customer);
    topUp(customer, walletId, "100.00");
    MockHttpSession admin = admin();

    postJson("/api/restrictions", admin, json("phone", phone, "reason", "suspicious"))
        .andExpect(jsonPath("$.code").value("CASE_REFERENCE_REQUIRED"));
    postJson("/api/restrictions", admin,
        json("phone", phone, "reason", "suspicious", "caseReference", "CASE-77"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("ADMIN_FREEZE"))
        .andExpect(jsonPath("$.caseReference").value("CASE-77"));

    assertThatThrownBy(() -> walletService.hold(UUID.fromString(walletId), BigDecimal.TEN,
        UUID.randomUUID())).isInstanceOf(WalletException.class)
        .extracting(e -> ((WalletException) e).getCode()).isEqualTo(ErrorCode.WALLET_RESTRICTED);
    assertThat(auditRecords.findByEntityId(walletId)).filteredOn(
        r -> r.getAction().equals("RESTRICT_WALLET")).extracting(AuditRecord::getActor)
        .containsExactly("USER:" + userIdOf(admin));
  }

  @Test
  void supportBlocksAndLiftsOnlyItsOwnKind() throws Exception {
    String phone = registerCustomer();
    MockHttpSession admin = admin();
    MockHttpSession support = newStaff("SUPPORT");
    String freezeId = read(postJson("/api/restrictions", admin,
        json("phone", phone, "reason", "fraud check", "caseReference", "CASE-1")).andReturn(),
        "$.id");
    String blockId = read(postJson("/api/restrictions", support,
        json("phone", phone, "reason", "customer call", "caseReference", "TICKET-9"))
        .andExpect(jsonPath("$.kind").value("SUPPORT_BLOCK")).andReturn(), "$.id");

    postJson("/api/restrictions/" + freezeId + "/lift", support, "")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("RESTRICTION_LIFT_NOT_ALLOWED"));
    postJson("/api/restrictions/" + blockId + "/lift", support, "")
        .andExpect(status().isNoContent());
    postJson("/api/restrictions/" + freezeId + "/lift", admin, "")
        .andExpect(status().isNoContent());
    postJson("/api/restrictions/" + freezeId + "/lift", admin, "")
        .andExpect(status().isNoContent());

    getAs("/api/restrictions?walletOf=" + phone, support).andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  @Test
  void customersCannotRestrict() throws Exception {
    String phone = registerCustomer();

    postJson("/api/restrictions", login(phone, PASSWORD),
        json("phone", phone, "reason", "x", "caseReference", "y"))
        .andExpect(status().isForbidden());
  }
}
