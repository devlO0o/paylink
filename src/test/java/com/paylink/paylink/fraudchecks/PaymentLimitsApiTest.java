package com.paylink.paylink.fraudchecks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** An admin sees and changes the payment limits without a redeploy (AC-29-B). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentLimitsApiTest {

  private static final String URL = "/api/admin/limits";

  @Autowired
  private MockMvc mvc;

  @Autowired
  private AuditRecordRepository auditRecords;

  @AfterEach
  void restoreLimits() throws Exception {
    change("5000", "30000", "5", "10000").andExpect(status().isOk());
  }

  private ResultActions change(String basic, String verified, String min, String max)
      throws Exception {
    return mvc.perform(put(URL).with(user("test").roles("ADMIN")).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"basicDaily": %s, "verifiedDaily": %s, "minPayment": %s, "maxPayment": %s}"""
            .formatted(basic, verified, min, max)));
  }

  @Test
  void adminChangesTheLimitsAndItIsAudited() throws Exception {
    change("6000", "30000", "5", "10000").andExpect(status().isOk());

    mvc.perform(get(URL).with(user("test").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.basicDaily").value(6000.0))
        .andExpect(jsonPath("$.verifiedDaily").value(30000.0))
        .andExpect(jsonPath("$.minPayment").value(5.0))
        .andExpect(jsonPath("$.maxPayment").value(10000.0));
    assertThat(auditRecords.findByEntityId("PAYMENT_LIMITS")).extracting(AuditRecord::getReason)
        .anySatisfy(reason -> assertThat(reason).contains("5000.00", "6000"));
  }

  @ParameterizedTest
  @CsvSource(nullValues = "-", value = {
      "0, 30000, 5, 10000",
      "5000, 30000, 5.001, 10000",
      "null, 30000, 5, 10000",
      "5000, 30000, 100, 99.99", // minimum above maximum
      "5000, 4999, 5, 10000"}) // basic above verified
  void invalidLimitsAreRefused(String basic, String verified, String min, String max)
      throws Exception {
    change(basic, verified, min, max)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_LIMITS"));
  }

  @Test
  void onlyAdminsSeeTheLimits() throws Exception {
    mvc.perform(get(URL).with(user("test").roles("SUPPORT"))).andExpect(status().isForbidden());
  }
}
