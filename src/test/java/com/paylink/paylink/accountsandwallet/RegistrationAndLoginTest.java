package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;

/** FR-01 registration with OTP, FR-02 login, sessions and CSRF. */
class RegistrationAndLoginTest extends ApiTestSupport {

  @Autowired
  private JdbcTemplate jdbc;

  @Test
  void registrationWithOtpCreatesBasicCustomerWalletAndLogin() throws Exception {
    String phone = registerCustomer();

    MockHttpSession session = login(phone, PASSWORD);
    getAs("/api/customers/me", session).andExpect(status().isOk())
        .andExpect(jsonPath("$.phone").value(phone))
        .andExpect(jsonPath("$.level").value("BASIC"))
        .andExpect(jsonPath("$.pinSet").value(false));
    getAs("/api/wallets/" + walletIdOf(session) + "/balance", session)
        .andExpect(jsonPath("$.available").value(0))
        .andExpect(jsonPath("$.held").value(0));
    getAs("/api/auth/me", session).andExpect(jsonPath("$.role").value("CUSTOMER"));
  }

  @Test
  void passwordIsStoredOnlyAsHash() throws Exception {
    String phone = registerCustomer();

    String hash = jdbc.queryForObject("select password_hash from user_account where login = ?",
        String.class, phone);
    assertThat(hash).startsWith("$2").doesNotContain(PASSWORD);
  }

  @Test
  void invalidPhoneIsRefused() throws Exception {
    for (String bad : new String[] {"0101234567", "01312345678", "+201012345678"}) {
      postJson("/api/customers/register/otp", null, json("phone", bad))
          .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PHONE"));
    }
  }

  @Test
  void threeWrongCodesKillTheOtp() throws Exception {
    String phone = newPhone();
    postJson("/api/customers/register/otp", null, json("phone", phone));
    String good = sms.code(phone);
    String wrong = good.equals("000000") ? "111111" : "000000";

    for (int i = 0; i < 3; i++) {
      postJson("/api/customers/register", null,
          json("phone", phone, "otp", wrong, "name", "X", "password", PASSWORD))
          .andExpect(jsonPath("$.code").value("OTP_INVALID"));
    }
    postJson("/api/customers/register", null,
        json("phone", phone, "otp", good, "name", "X", "password", PASSWORD))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("OTP_INVALID"));
  }

  @Test
  void expiredOtpIsRefused() throws Exception {
    String phone = newPhone();
    postJson("/api/customers/register/otp", null, json("phone", phone));
    jdbc.update("update otp_code set expires_at = now() - interval '1 minute' where phone = ?",
        phone);

    postJson("/api/customers/register", null,
        json("phone", phone, "otp", sms.code(phone), "name", "X", "password", PASSWORD))
        .andExpect(jsonPath("$.code").value("OTP_INVALID"));
  }

  @Test
  void duplicateRegistrationAndShortPasswordAreRefused() throws Exception {
    String phone = registerCustomer();
    postJson("/api/customers/register/otp", null, json("phone", phone))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PHONE_ALREADY_REGISTERED"));

    String other = newPhone();
    postJson("/api/customers/register/otp", null, json("phone", other));
    postJson("/api/customers/register", null,
        json("phone", other, "otp", sms.code(other), "name", "X", "password", "short"))
        .andExpect(jsonPath("$.code").value("INVALID_PASSWORD"));
  }

  @Test
  void wrongPasswordAnonymousAndMissingCsrfAreRejected() throws Exception {
    String phone = registerCustomer();

    postJson("/api/auth/login", new MockHttpSession(), json("login", phone, "password", "nope"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("BAD_CREDENTIALS"));
    mvc.perform(get("/api/customers/me")).andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json("login", phone, "password", PASSWORD)))
        .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  void logoutEndsTheSession() throws Exception {
    MockHttpSession session = login(registerCustomer(), PASSWORD);

    postJson("/api/auth/logout", session, "").andExpect(status().isNoContent());
    getAs("/api/auth/me", session).andExpect(status().isUnauthorized());
  }
}
