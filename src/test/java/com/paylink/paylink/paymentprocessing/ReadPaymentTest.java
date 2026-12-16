package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.agent;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static com.paylink.paylink.LoginAndPin.support;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Reading a payment: a customer sees only their own, support sees all. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FakeTeammates.class})
class ReadPaymentTest {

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

  private UUID customerId;

  @BeforeEach
  void newCustomer() {
    fakes.reset();
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, customerId);
    wallets.topUp(fakes.customerWallet(customerId), new BigDecimal("1000.00"), TopUpSource.CARD);
  }

  // ---------- GET /api/payments/{id} ----------

  @Test
  void customerReadsTheirOwnPayment() throws Exception {
    Payment payment = pay(null);

    byId(customer(customerId), payment.getId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paymentId").value(payment.getId().toString()))
        .andExpect(jsonPath("$.reference").value(payment.getReference()))
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.amount").value(350.00))
        .andExpect(jsonPath("$.fee").value(2.50))
        .andExpect(jsonPath("$.total").value(352.50));
  }

  /** Reading works, so it is 200. Only the pay request answers 422 for a refunded payment. */
  @Test
  void refundedPaymentIsReadWithItsReason() throws Exception {
    Payment payment = payRefused();

    byId(customer(customerId), payment.getId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REFUNDED"))
        .andExpect(jsonPath("$.reason").value("wrong meter"));
  }

  /** The same answer as for a payment that does not exist, so nobody learns that it does. */
  @Test
  void customerCannotReadAnotherCustomersPayment() throws Exception {
    Payment payment = pay(null);
    UUID otherCustomer = wallets.createCustomer("Omar",
        UUID.randomUUID().toString().substring(0, 20)).getId();

    assertNotFound(byId(customer(otherCustomer), payment.getId()));
  }

  @Test
  void supportReadsAnyPayment() throws Exception {
    Payment payment = pay(null);

    byId(support(), payment.getId())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.reference").value(payment.getReference()));
  }

  /** Only the customer and support are allowed, also when this agent made the payment. */
  @Test
  void agentCannotReadPayments() throws Exception {
    UUID agentId = wallets.createAgent("Shop", UUID.randomUUID().toString()).getId();
    Payment payment = pay(agentId);

    assertNotFound(byId(agent(agentId), payment.getId()));
  }

  @Test
  void missingPaymentIsNotFound() throws Exception {
    assertNotFound(byId(support(), UUID.randomUUID()));
  }

  @Test
  void wrongIdIsBadRequest() throws Exception {
    assertBadRequest(byId(support(), "abc"));
  }

  // ---------- GET /api/payments?reference= ----------

  @Test
  void supportFindsThePaymentWithItsFullHistory() throws Exception {
    Payment payment = payRefused();

    byReference(support(), payment.getReference())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.payment.paymentId").value(payment.getId().toString()))
        .andExpect(jsonPath("$.payment.status").value("REFUNDED"))
        .andExpect(jsonPath("$.history[*].to").value(
            contains("INITIATED", "FUNDS_HELD", "SENT_TO_BILLER", "FAILED", "REFUNDED")))
        .andExpect(jsonPath("$.history[0].from").value(nullValue()))
        .andExpect(jsonPath("$.history[3].from").value("SENT_TO_BILLER"))
        .andExpect(jsonPath("$.history[3].event").value("refuse"))
        .andExpect(jsonPath("$.history[3].reason").value("wrong meter"))
        .andExpect(jsonPath("$.history[3].at").isNotEmpty());
  }

  /** AC-28-C: who looked at which payment. */
  @Test
  void searchIsSavedInTheAuditLog() throws Exception {
    Payment payment = pay(null);

    byReference(support(), payment.getReference());

    assertThat(audit(payment.getReference())).singleElement().asString().startsWith("USER:");
  }

  @Test
  void onlySupportSearchesByReference() throws Exception {
    Payment payment = pay(null);
    UUID agentId = wallets.createAgent("Shop", UUID.randomUUID().toString()).getId();

    for (RequestPostProcessor user : List.of(customer(customerId), agent(agentId))) {
      byReference(user, payment.getReference())
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    assertThat(audit(payment.getReference())).isEmpty();
  }

  @Test
  void missingReferenceIsNotFound() throws Exception {
    assertNotFound(byReference(support(), "P-nobody"));
  }

  @Test
  void searchWithoutReferenceIsBadRequest() throws Exception {
    assertBadRequest(mockMvc.perform(get("/api/payments").with(support())));
  }

  // ---------- both ----------

  @Test
  void loginIsRequired() throws Exception {
    mockMvc.perform(get("/api/payments/" + UUID.randomUUID()))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get("/api/payments").param("reference", "P-1"))
        .andExpect(status().isUnauthorized());
  }

  // ---------- helpers ----------

  private Payment pay(UUID agentId) {
    PayBillRequest request = new PayBillRequest(null, UUID.randomUUID(),
        Map.of("meterNumber", "123456"), new BigDecimal("350.00"), PIN);
    return service.pay(customerId, agentId, request, UUID.randomUUID().toString());
  }

  private Payment payRefused() {
    fakes.billerAnswer = () -> new BillerResponse(BillerResult.REFUSED, null, "wrong meter");
    return pay(null);
  }

  private ResultActions byId(RequestPostProcessor user, Object id) throws Exception {
    return mockMvc.perform(get("/api/payments/" + id).with(user));
  }

  private ResultActions byReference(RequestPostProcessor user, String reference)
      throws Exception {
    return mockMvc.perform(get("/api/payments").param("reference", reference).with(user));
  }

  private static void assertNotFound(ResultActions answer) throws Exception {
    answer.andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("payment not found"));
  }

  private static void assertBadRequest(ResultActions answer) throws Exception {
    answer.andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.detail").isNotEmpty());
  }

  private List<String> audit(String reference) {
    return jdbc.queryForList("select actor from audit_log where action = 'VIEW_PAYMENT'"
        + " and entity_type = 'PAYMENT' and entity_id = ?", String.class, reference);
  }
}
