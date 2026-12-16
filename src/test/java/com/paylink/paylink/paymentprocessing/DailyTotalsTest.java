package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.admin;
import static com.paylink.paylink.LoginAndPin.agent;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static com.paylink.paylink.LoginAndPin.support;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** The totals of one day for the admin. Every test uses its own day, the fee is always 2.50. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FakeTeammates.class})
class DailyTotalsTest {

  private static final UUID ELECTRICITY = UUID.randomUUID();
  private static final UUID OTHER_ELECTRICITY = UUID.randomUUID();
  private static final UUID WATER = UUID.randomUUID();
  private static final UUID DISABLED = UUID.randomUUID();
  private static final UUID ELECTROCO = UUID.randomUUID();
  private static final UUID AQUACO = UUID.randomUUID();

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private PaymentService service;

  @Autowired
  private FakeTeammates fakes;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @MockitoBean
  private ServiceCatalog catalog;

  private UUID customerId;

  @BeforeEach
  void customerWithMoney() {
    fakes.reset();
    when(catalog.find(ELECTRICITY)).thenReturn(serviceOf(ELECTROCO));
    when(catalog.find(OTHER_ELECTRICITY)).thenReturn(serviceOf(ELECTROCO));
    when(catalog.find(WATER)).thenReturn(serviceOf(AQUACO));
    when(catalog.find(DISABLED)).thenReturn(Optional.empty());
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, customerId);
    wallets.topUp(fakes.customerWallet(customerId), new BigDecimal("2000.00"), TopUpSource.CARD);
  }

  // ---------- the numbers ----------

  @Test
  void addsUpOnlyTheCompletedPayments() throws Exception {
    Instant noon = Instant.parse("2026-01-10T10:00:00Z");
    UUID agentId = wallets.createAgent("Shop", UUID.randomUUID().toString()).getId();
    pay(noon, null, ELECTRICITY, "350.00", BillerResult.CONFIRMED);
    pay(noon, agentId, WATER, "100.00", BillerResult.CONFIRMED);
    pay(noon, null, WATER, "40.00", BillerResult.REFUSED);
    pay(noon, null, WATER, "30.00", BillerResult.TIMEOUT);
    pay(noon, null, WATER, "20.00", BillerResult.ACCEPTED_PENDING);

    totals("2026-01-10")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.date").value("2026-01-10"))
        .andExpect(jsonPath("$.completedPayments").value(2))
        .andExpect(jsonPath("$.total").value(455.00))
        .andExpect(jsonPath("$.fees").value(5.00))
        .andExpect(jsonPath("$.commissions").value(1.00));
  }

  @Test
  void countsTheFailedPaymentsOfEachBiller() throws Exception {
    Instant noon = Instant.parse("2026-01-11T10:00:00Z");
    pay(noon, null, ELECTRICITY, "10.00", BillerResult.REFUSED);
    pay(noon, null, OTHER_ELECTRICITY, "10.00", BillerResult.REFUSED);
    pay(noon, null, WATER, "10.00", BillerResult.REFUSED);
    // not failures of the biller: no answer yet, completed, and stopped by our own checks
    pay(noon, null, WATER, "10.00", BillerResult.TIMEOUT);
    pay(noon, null, WATER, "10.00", BillerResult.CONFIRMED);
    fakes.fraudResult = new FraudResult(false, "daily limit reached");
    pay(noon, null, WATER, "10.00", BillerResult.REFUSED);

    totals("2026-01-11")
        .andExpect(jsonPath("$.failures.length()").value(2))
        .andExpect(failed(ELECTROCO, 2))
        .andExpect(failed(AQUACO, 1));
  }

  /** The catalog does not find a disabled service, but its failures must not disappear. */
  @Test
  void failuresOfDisabledServiceAreCountedWithoutBiller() throws Exception {
    pay(Instant.parse("2026-01-12T10:00:00Z"), null, DISABLED, "10.00", BillerResult.REFUSED);

    totals("2026-01-12")
        .andExpect(jsonPath("$.failures.length()").value(1))
        .andExpect(jsonPath("$.failures[0].billerId").value(nullValue()))
        .andExpect(jsonPath("$.failures[0].failed").value(1));
  }

  @Test
  void dayWithoutPaymentsIsZero() throws Exception {
    totals("2026-01-13")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.completedPayments").value(0))
        .andExpect(jsonPath("$.total").value(0))
        .andExpect(jsonPath("$.fees").value(0))
        .andExpect(jsonPath("$.commissions").value(0))
        .andExpect(jsonPath("$.failures").isEmpty());
  }

  // ---------- the day ----------

  /** Cairo is 2 hours before UTC in winter, and 3 in summer. */
  @ParameterizedTest
  @CsvSource({
      "2026-01-15, 2026-01-14T22:00:00Z, 2026-01-15T22:00:00Z",
      "2026-07-15, 2026-07-14T21:00:00Z, 2026-07-15T21:00:00Z"})
  void dayIsFromMidnightToMidnightInCairo(String day, Instant start, Instant nextDay)
      throws Exception {
    for (Instant time : List.of(start.minusMillis(1), start, nextDay.minusMillis(1), nextDay)) {
      pay(time, null, ELECTRICITY, "10.00", BillerResult.CONFIRMED);
      pay(time, null, ELECTRICITY, "10.00", BillerResult.REFUSED);
    }

    totals(day)
        .andExpect(jsonPath("$.completedPayments").value(2))
        .andExpect(failed(ELECTROCO, 2));
  }

  // ---------- who may ask, and bad requests ----------

  @Test
  void onlyAdminSeesTheTotals() throws Exception {
    for (RequestPostProcessor user : List.of(customer(customerId), agent(UUID.randomUUID()),
        support())) {
      totals(user, "2026-01-10").andExpect(status().isForbidden());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "?date=", "?date=16-12-2026", "?date=2026-02-30"})
  void missingOrWrongDateIsBadRequest(String query) throws Exception {
    mockMvc.perform(get("/api/admin/daily-totals" + query).with(admin()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.detail").isNotEmpty());
  }

  // ---------- helpers ----------

  private static Optional<ServiceInfo> serviceOf(UUID billerId) {
    return Optional.of(new ServiceInfo(BillerCategory.ELECTRICITY, billerId));
  }

  /** Makes a real payment, then moves it to the time the test needs. */
  private void pay(Instant time, UUID agentId, UUID serviceId, String amount,
      BillerResult answer) {
    fakes.billerAnswer = () -> new BillerResponse(answer, null, null);
    PayBillRequest request = new PayBillRequest(null, serviceId, Map.of("meterNumber", "123456"),
        new BigDecimal(amount), PIN);
    UUID id = service.pay(customerId, agentId, request, UUID.randomUUID().toString()).getId();
    Timestamp at = Timestamp.from(time);
    jdbc.update("update payment set created_at = ?, updated_at = ? where id = ?", at, at, id);
    jdbc.update("update payment set completed_at = ? where id = ? and completed_at is not null",
        at, id);
  }

  private ResultActions totals(String date) throws Exception {
    return totals(admin(), date);
  }

  private ResultActions totals(RequestPostProcessor user, String date) throws Exception {
    return mockMvc.perform(get("/api/admin/daily-totals").param("date", date).with(user));
  }

  private static ResultMatcher failed(UUID billerId, int times) {
    return jsonPath("$.failures[?(@.billerId == '" + billerId + "')].failed")
        .value(contains(times));
  }
}
