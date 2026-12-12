package com.paylink.paylink.accountsandwallet;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.notifications.SmsSender;
import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Shared setup for API tests: real Postgres, MockMvc with security, an SMS inbox. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ApiTestSupport.SmsInboxConfig.class})
@AutoConfigureMockMvc
abstract class ApiTestSupport {

  static final String PASSWORD = "password123";
  static final String ADMIN_PASSWORD = "test-admin-password";
  private static final AtomicLong PHONES = new AtomicLong();

  @Autowired
  MockMvc mvc;

  @Autowired
  SmsInbox sms;

  /** Captures SMS messages instead of logging them, so tests can read the OTP. */
  static class SmsInbox implements SmsSender {
    private final Map<String, String> last = new ConcurrentHashMap<>();

    @Override
    public void send(String phone, String message) {
      last.put(phone, message);
    }

    String code(String phone) {
      Matcher m = Pattern.compile("\\d{6}").matcher(last.get(phone));
      m.find();
      return m.group();
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class SmsInboxConfig {
    @Bean
    @Primary
    SmsInbox smsInbox() {
      return new SmsInbox();
    }
  }

  static String newPhone() {
    return "010" + String.format("%08d", PHONES.incrementAndGet());
  }

  /** Builds a small JSON object; strings are quoted, numbers and null are not. */
  static String json(Object... keysAndValues) {
    StringBuilder out = new StringBuilder("{");
    for (int i = 0; i < keysAndValues.length; i += 2) {
      Object value = keysAndValues[i + 1];
      out.append(i == 0 ? "" : ",").append('"').append(keysAndValues[i]).append("\":")
          .append(value == null || value instanceof Number ? value : "\"" + value + "\"");
    }
    return out.append('}').toString();
  }

  static String read(MvcResult result, String path) throws Exception {
    Object value = JsonPath.read(result.getResponse().getContentAsString(), path);
    return String.valueOf(value);
  }

  ResultActions postJson(String url, MockHttpSession session, String body) throws Exception {
    MockHttpServletRequestBuilder request = post(url).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(body);
    return mvc.perform(session == null ? request : request.session(session));
  }

  ResultActions getAs(String url, MockHttpSession session) throws Exception {
    return mvc.perform(get(url).session(session));
  }

  MockHttpSession login(String login, String password) throws Exception {
    MockHttpSession session = new MockHttpSession();
    postJson("/api/auth/login", session, json("login", login, "password", password))
        .andExpect(status().isOk());
    return session;
  }

  /** Registers a customer through the real OTP flow and returns its phone. */
  String registerCustomer() throws Exception {
    String phone = newPhone();
    postJson("/api/customers/register/otp", null, json("phone", phone))
        .andExpect(status().isAccepted());
    postJson("/api/customers/register", null, json("phone", phone, "otp", sms.code(phone),
        "name", "Test Customer", "password", PASSWORD)).andExpect(status().isCreated());
    return phone;
  }

  String walletIdOf(MockHttpSession customer) throws Exception {
    return read(getAs("/api/customers/me", customer).andReturn(), "$.walletId");
  }

  void topUp(MockHttpSession customer, String walletId, String amount) throws Exception {
    postJson("/api/wallets/" + walletId + "/top-ups", customer,
        json("amount", new BigDecimal(amount), "source", "CARD"))
        .andExpect(status().isCreated());
  }
}
