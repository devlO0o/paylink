package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;

/** FR-03 balance, FR-08 history, top-up, FR-02 PIN, NFR-06 owner-only access. */
class WalletEndpointsTest extends ApiTestSupport {

  @Autowired
  private WalletService walletService;

  @Autowired
  private JdbcTemplate jdbc;

  @Test
  void balanceShowsAvailableHeldAndTotal() throws Exception {
    // AC-03-B: 500.00 posted with a 125.00 hold -> 375.00 available, 125.00 held
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    String walletId = walletIdOf(customer);
    topUp(customer, walletId, "500.00");
    walletService.hold(UUID.fromString(walletId), new BigDecimal("125.00"), UUID.randomUUID());

    getAs("/api/wallets/" + walletId + "/balance", customer).andExpect(status().isOk())
        .andExpect(jsonPath("$.available").value(375.0))
        .andExpect(jsonPath("$.held").value(125.0))
        .andExpect(jsonPath("$.total").value(500.0));
  }

  @Test
  void topUpTakesOnlyCardOrBankTransfer() throws Exception {
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    String walletId = walletIdOf(customer);

    postJson("/api/wallets/" + walletId + "/top-ups", customer,
        json("amount", new BigDecimal("50"), "source", "BANK_TRANSFER"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.available").value(50.0));
    postJson("/api/wallets/" + walletId + "/top-ups", customer,
        json("amount", new BigDecimal("50"), "source", "AGENT_CASH"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_TOP_UP_SOURCE"));
    postJson("/api/wallets/" + walletId + "/top-ups", customer,
        json("amount", new BigDecimal("1.005"), "source", "CARD"))
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
  }

  @Test
  void historyIsPagedNewestFirst() throws Exception {
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    String walletId = walletIdOf(customer);
    topUp(customer, walletId, "1.00");
    topUp(customer, walletId, "2.00");
    topUp(customer, walletId, "3.00");

    getAs("/api/wallets/" + walletId + "/history?size=2", customer).andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(2))
        .andExpect(jsonPath("$.items[0].amount").value(3.0))
        .andExpect(jsonPath("$.items[0].type").value("TOP_UP"))
        .andExpect(jsonPath("$.items[1].amount").value(2.0))
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2));
    getAs("/api/wallets/" + walletId + "/history?size=101", customer)
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PAGE"));
  }

  @Test
  void customerCannotTouchAnotherCustomersWallet() throws Exception {
    MockHttpSession alice = login(registerCustomer(), PASSWORD);
    MockHttpSession bob = login(registerCustomer(), PASSWORD);
    String bobWallet = walletIdOf(bob);

    getAs("/api/wallets/" + bobWallet + "/balance", alice).andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("NOT_WALLET_OWNER"));
    getAs("/api/wallets/" + bobWallet + "/history", alice).andExpect(status().isForbidden());
    postJson("/api/wallets/" + bobWallet + "/top-ups", alice,
        json("amount", new BigDecimal("5"), "source", "CARD")).andExpect(status().isForbidden());
  }

  @Test
  void staffCannotReadWallets() throws Exception {
    MockHttpSession customer = login(registerCustomer(), PASSWORD);
    MockHttpSession admin = login(AdminBootstrap.LOGIN, ADMIN_PASSWORD);

    getAs("/api/wallets/" + walletIdOf(customer) + "/balance", admin)
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  void pinNeedsFreshOtpAndIsStoredHashed() throws Exception {
    String phone = registerCustomer();
    MockHttpSession customer = login(phone, PASSWORD);
    String oldRegistrationCode = sms.code(phone);

    setPin(customer, oldRegistrationCode, "1234")
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
    postJson("/api/customers/me/pin/otp", customer, "").andExpect(status().isAccepted());
    setPin(customer, sms.code(phone), "12a4").andExpect(jsonPath("$.code").value("INVALID_PIN"));
    setPin(customer, sms.code(phone), "1234").andExpect(status().isNoContent());

    getAs("/api/customers/me", customer).andExpect(jsonPath("$.pinSet").value(true));
    String hash = jdbc.queryForObject("select pin_hash from customer where phone = ?",
        String.class, phone);
    assertThat(hash).startsWith("$2").isNotEqualTo("1234");
  }

  private org.springframework.test.web.servlet.ResultActions setPin(MockHttpSession session,
      String otp, String pin) throws Exception {
    return mvc.perform(put("/api/customers/me/pin").session(session).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(json("otp", otp, "pin", pin)));
  }
}
