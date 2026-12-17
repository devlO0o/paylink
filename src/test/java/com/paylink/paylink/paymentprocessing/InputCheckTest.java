package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.Wallet;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.PaymentInputValidator;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** AC-11-B: a wrong meter number stops before the payment is saved. Only the biller is fake. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InputCheckTest {

  private static final String ELECTRICITY = "00000000-0000-0000-0000-0000000000a1";
  private static final String GOOD_METER = "{\"meterNumber\": \"123456\"}";

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @MockitoBean
  private BillerGateway biller;

  /** The real one, a spy only so that one test can change its answer. */
  @MockitoSpyBean
  private PaymentInputValidator validator;

  private final String key = UUID.randomUUID().toString();
  private UUID customerId;

  @BeforeEach
  void customerWithMoney() {
    when(biller.pay(any(), any(), any(), any()))
        .thenReturn(new BillerResponse(BillerResult.CONFIRMED, "EL-1", null));
    customerId = wallets.createCustomer("Sara", key.substring(0, 20)).getId();
    setPin(jdbc, customerId);
    wallets.topUp(wallets.customerWallet(customerId), new BigDecimal("1000.00"),
        TopUpSource.CARD);
  }

  @Test
  void goodMeterIsPaid() throws Exception {
    pay(ELECTRICITY, GOOD_METER, "350.00")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"meterNumber\": null}", "{\"meterNumber\": \"123\"}",
      "{\"meterNumber\": \"12345a\"}", "{\"phoneNumber\": \"01000000000\"}"})
  void wrongMeterIsBadRequest(String inputValues) throws Exception {
    pay(ELECTRICITY, inputValues, "350.00")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.detail").value("Meter number is missing or invalid"));

    assertNothingHappened();
  }

  @Test
  void amountOverTheLimitOfTheServiceIsBadRequest() throws Exception {
    pay(ELECTRICITY, GOOD_METER, "10000.01")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));

    assertNothingHappened();
  }

  @Test
  void unknownServiceIsNotFound() throws Exception {
    pay(UUID.randomUUID().toString(), GOOD_METER, "350.00")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("SERVICE_NOT_FOUND"));

    assertNothingHappened();
  }

  /** Nothing was saved for the wrong number, so the app can correct it and keep its key. */
  @Test
  void sameKeyWorksAfterTheNumberIsCorrected() throws Exception {
    pay(ELECTRICITY, "{\"meterNumber\": \"123\"}", "350.00").andExpect(status().isBadRequest());

    pay(ELECTRICITY, GOOD_METER, "350.00").andExpect(status().isOk());
  }

  /** The rules can change after a payment, and its repeated request must still get it back. */
  @Test
  void oldPaymentWithTheSameKeyIsNotCheckedAgain() throws Exception {
    String first = pay(ELECTRICITY, GOOD_METER, "350.00").andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    doThrow(new WalletException(ErrorCode.INVALID_INPUT, "the rules changed"))
        .when(validator).validate(any(), any(), any());

    String second = pay(ELECTRICITY, GOOD_METER, "350.00").andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertThat(second).isEqualTo(first);
  }

  private ResultActions pay(String serviceId, String inputValues, String amount)
      throws Exception {
    return mockMvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .header("Idempotency-Key", key)
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"serviceId": "%s", "inputValues": %s, "amount": %s, "pin": "%s"}
            """.formatted(serviceId, inputValues, amount, PIN)));
  }

  private void assertNothingHappened() {
    Wallet wallet = wallets.getWallet(wallets.customerWallet(customerId));
    assertThat(wallet.getAvailableBalance()).isEqualByComparingTo("1000.00");
    assertThat(wallet.getHeldBalance()).isEqualByComparingTo("0");
    assertThat(jdbc.queryForObject("select count(*) from payment where customer_id = ?",
        Integer.class, customerId)).isZero();
    verify(biller, never()).pay(any(), any(), any(), any());
  }
}
