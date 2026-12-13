package com.paylink.paylink.feesandcommissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Fees through the contract and the endpoints: quote, fee rules and promotions (FR-29). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FeeApiTest.FakeCatalog.class})
class FeeApiTest {

  @Autowired
  private MockMvc mvc;

  @Autowired
  private FeeCalculator fees;

  @Autowired
  private FakeCatalog catalog;

  @Autowired
  private AuditRecordRepository auditRecords;

  /** Stands in for Tarek's biller catalog. */
  @Primary
  static class FakeCatalog implements ServiceCatalog {

    private final Map<UUID, ServiceInfo> services = new ConcurrentHashMap<>();

    @Override
    public Optional<ServiceInfo> find(UUID serviceId) {
      return Optional.ofNullable(services.get(serviceId));
    }

    UUID add(BillerCategory category, UUID billerId) {
      UUID id = UUID.randomUUID();
      services.put(id, new ServiceInfo(category, billerId));
      return id;
    }
  }

  private UUID service(BillerCategory category) {
    return catalog.add(category, UUID.randomUUID());
  }

  private ResultActions as(String role, MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.with(user("test").roles(role)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON));
  }

  private ResultActions quote(UUID serviceId, String amount) throws Exception {
    return as("CUSTOMER", get("/api/fees/quote").param("serviceId", serviceId.toString())
        .param("amount", amount));
  }

  private ResultActions promote(UUID billerId, Instant start, Instant end) throws Exception {
    return as("ADMIN", post("/api/admin/promotions").content("""
        {"billerId": "%s", "startsAt": "%s", "endsAt": "%s"}""".formatted(billerId, start, end)));
  }

  // ---------- fee and commission ----------

  @ParameterizedTest
  @CsvSource({"ELECTRICITY, 350.00, 2.50", "WATER, 350.00, 2.50", "MOBILE, 50.00, 1.00",
      "MOBILE, 200.00, 3.00", "INTERNET, 200.00, 2.00", "INTERNET, 200.01, 4.00"})
  void everyCategoryUsesItsOwnRule(BillerCategory category, String amount, String fee) {
    assertThat(fees.calculate(service(category), new BigDecimal(amount)))
        .isEqualByComparingTo(fee);
  }

  @Test
  void commissionIsFortyPercent() {
    assertThat(fees.commission(new BigDecimal("2.50"))).isEqualByComparingTo("1.00");
  }

  @Test
  void unknownServiceHasNoFee() {
    assertThatThrownBy(() -> fees.calculate(UUID.randomUUID(), BigDecimal.TEN))
        .isInstanceOf(WalletException.class).hasMessage("service not found");
  }

  // ---------- quote (AC-13-D) ----------

  @Test
  void quoteShowsBillFeeAndTotal() throws Exception {
    quote(service(BillerCategory.ELECTRICITY), "350.00")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.amount").value(350.00))
        .andExpect(jsonPath("$.fee").value(2.50))
        .andExpect(jsonPath("$.total").value(352.50));
  }

  @Test
  void quoteIsForCustomersAndAgents() throws Exception {
    String url = "/api/fees/quote?amount=10&serviceId=" + service(BillerCategory.WATER);

    as("AGENT", get(url)).andExpect(status().isOk());
    as("SUPPORT", get(url)).andExpect(status().isForbidden());
    mvc.perform(get(url)).andExpect(status().isUnauthorized());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "10.001", "1E+400"})
  void quoteRefusesAnInvalidAmount(String amount) throws Exception {
    quote(service(BillerCategory.WATER), amount)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
  }

  @Test
  void quoteForAnUnknownServiceIsNotFound() throws Exception {
    quote(UUID.randomUUID(), "10.00")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("SERVICE_NOT_FOUND"));
  }

  // ---------- fee rules (AC-29-B) ----------

  @Test
  void changedFeeAppliesToTheNextPaymentAndIsAudited() throws Exception {
    UUID water = service(BillerCategory.WATER);
    UUID electricity = service(BillerCategory.ELECTRICITY);
    try {
      as("ADMIN", put("/api/admin/fees/WATER").content("{\"fixedFee\": 3.75}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.type").value("FIXED"))
          .andExpect(jsonPath("$.fixedFee").value(3.75));

      assertThat(fees.calculate(water, BigDecimal.TEN)).isEqualByComparingTo("3.75");
      assertThat(fees.calculate(electricity, BigDecimal.TEN)).isEqualByComparingTo("2.50");
      assertThat(auditRecords.findByEntityId("WATER")).extracting(AuditRecord::getReason)
          .anySatisfy(reason -> assertThat(reason).contains("2.50", "3.75"));
    } finally {
      as("ADMIN", put("/api/admin/fees/WATER").content("{\"fixedFee\": 2.50}"));
    }
  }

  @Test
  void feeRulesAreListed() throws Exception {
    as("ADMIN", get("/api/admin/fees"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(4))
        .andExpect(jsonPath("$[?(@.category == 'MOBILE')].percent").value(1.5))
        .andExpect(jsonPath("$[?(@.category == 'INTERNET')].threshold").value(200.0));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "WATER    | {}",
      "WATER    | {\"fixedFee\": -1}",
      "WATER    | {\"fixedFee\": 1.005}",
      "WATER    | {\"fixedFee\": 1E+30}",
      "WATER    | {\"percent\": 1.5, \"minFee\": 1}",
      "WATER    | {\"fixedFee\": 1, \"minFee\": 1}",
      "MOBILE   | {\"percent\": 100.01, \"minFee\": 1}",
      "MOBILE   | {\"percent\": 1.5}",
      "INTERNET | {\"threshold\": 200, \"lowFee\": 2}"})
  void invalidFeeRuleIsRefused(String category, String body) throws Exception {
    as("ADMIN", put("/api/admin/fees/" + category).content(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_FEE_RULE"));
  }

  @Test
  void onlyAdminsManageFees() throws Exception {
    as("FINANCE", get("/api/admin/fees")).andExpect(status().isForbidden());
    as("CUSTOMER", put("/api/admin/fees/WATER").content("{\"fixedFee\": 0}"))
        .andExpect(status().isForbidden());
    as("ADMIN", put("/api/admin/fees/GAS").content("{\"fixedFee\": 0}"))
        .andExpect(status().isBadRequest());
  }

  // ---------- promotions (AC-29-C) ----------

  @Test
  void promotionIsFreeForItsBillerOnly() throws Exception {
    UUID biller = UUID.randomUUID();
    UUID promoted = catalog.add(BillerCategory.ELECTRICITY, biller);
    Instant now = Instant.now();

    promote(biller, now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(1)))
        .andExpect(status().isCreated());

    assertThat(fees.calculate(promoted, BigDecimal.TEN)).isEqualByComparingTo("0");
    assertThat(fees.calculate(service(BillerCategory.ELECTRICITY), BigDecimal.TEN))
        .isEqualByComparingTo("2.50");
  }

  @Test
  void endedPromotionIsNoLongerFree() throws Exception {
    UUID biller = UUID.randomUUID();
    UUID promoted = catalog.add(BillerCategory.ELECTRICITY, biller);
    Instant now = Instant.now();
    String id = idOf(promote(biller, now.minusSeconds(60), now.plusSeconds(600)));

    String url = "/api/admin/promotions/" + id + "/end";
    String endedAt = JsonPath.read(as("ADMIN", post(url)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString(), "$.endsAt");

    assertThat(fees.calculate(promoted, BigDecimal.TEN)).isEqualByComparingTo("2.50");
    // a repeat changes nothing
    as("ADMIN", post(url)).andExpect(jsonPath("$.endsAt").value(endedAt));
    assertThat(auditRecords.findByEntityId(id)).extracting(AuditRecord::getAction)
        .containsExactlyInAnyOrder("CREATE_PROMOTION", "END_PROMOTION");
  }

  @Test
  void cancelledFuturePromotionLeavesItsDatesFree() throws Exception {
    UUID biller = UUID.randomUUID();
    Instant start = Instant.now().plus(Duration.ofDays(2));
    String id = idOf(promote(biller, start, start.plus(Duration.ofDays(1))));

    as("ADMIN", post("/api/admin/promotions/" + id + "/end")).andExpect(status().isOk());

    promote(biller, start.minus(Duration.ofDays(1)), start.plus(Duration.ofDays(1)))
        .andExpect(status().isCreated());
  }

  @Test
  void oneBillerCannotHaveOverlappingPromotions() throws Exception {
    UUID biller = UUID.randomUUID();
    Instant start = Instant.now();
    Instant end = start.plus(Duration.ofDays(1));
    promote(biller, start, end).andExpect(status().isCreated());

    promote(biller, end.minusSeconds(1), end.plusSeconds(60))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("PROMOTION_OVERLAP"));
    promote(biller, end, end.plusSeconds(60)).andExpect(status().isCreated());
    promote(UUID.randomUUID(), start, end).andExpect(status().isCreated());
  }

  @Test
  void invalidPromotionIsRefused() throws Exception {
    Instant now = Instant.now();

    promote(UUID.randomUUID(), now.plusSeconds(60), now.plusSeconds(60))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PROMOTION"));
    promote(UUID.randomUUID(), now.minusSeconds(60), now.minusSeconds(1))
        .andExpect(status().isBadRequest());
    as("ADMIN", post("/api/admin/promotions").content("{}")).andExpect(status().isBadRequest());
    as("ADMIN", post("/api/admin/promotions/" + UUID.randomUUID() + "/end"))
        .andExpect(status().isNotFound());
  }

  private static String idOf(ResultActions created) throws Exception {
    return JsonPath.read(created.andExpect(status().isCreated()).andReturn().getResponse()
        .getContentAsString(), "$.id");
  }
}
