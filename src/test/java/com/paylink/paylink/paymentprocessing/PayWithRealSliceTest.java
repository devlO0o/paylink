package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.agent;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** A payment with the real fees, fraud checks and wallets. Only the biller side is fake. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PayWithRealSliceTest.FakeBillerSide.class})
class PayWithRealSliceTest {

  @Autowired
  private MockMvc mvc;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  private UUID customerId;
  private UUID walletId;

  /** Every service is electricity, and the biller always confirms. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FakeBillerSide {

    @Bean
    @Primary
    ServiceCatalog catalog() {
      return id -> Optional.of(new ServiceInfo(BillerCategory.ELECTRICITY, id));
    }

    @Bean
    @Primary
    BillerGateway gateway() {
      return (service, reference, input, amount) ->
          new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    }
  }

  @BeforeEach
  void customerWithMoney() {
    customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, customerId);
    walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("6000.00"), TopUpSource.CARD);
  }

  private ResultActions pay(UUID agentId, String amount) throws Exception {
    return mvc.perform(post("/api/payments")
        .with(agentId == null ? customer(customerId) : agent(agentId)).with(csrf())
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"customerId": "%s", "serviceId": "00000000-0000-0000-0000-0000000000a1",
             "inputValues": {"meterNumber": "123456"}, "amount": %s,
             "pin": "%s"}""".formatted(customerId, amount, PIN)));
  }

  private BigDecimal available(UUID wallet) {
    return wallets.getWallet(wallet).getAvailableBalance();
  }

  @Test
  void agentPaymentSplitsTheRealFee() throws Exception {
    UUID agentId = wallets.createAgent("Corner Shop", UUID.randomUUID().toString()
        .substring(0, 20)).getId();
    BigDecimal feesBefore = available(wallets.feeIncomeWallet());

    pay(agentId, "350.00").andExpect(status().isOk()).andExpect(jsonPath("$.fee").value(2.50));

    assertThat(available(walletId)).isEqualByComparingTo("5647.50");
    assertThat(available(wallets.agentWallet(agentId))).isEqualByComparingTo("1.00");
    assertThat(available(wallets.feeIncomeWallet()).subtract(feesBefore))
        .isEqualByComparingTo("1.50");
  }

  @Test
  void dailyLimitRejectsWithoutTouchingTheMoney() throws Exception {
    pay(null, "5000.00").andExpect(status().isOk());

    pay(null, "5.00").andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.reason").value("the daily limit of 5000.00 EGP would be exceeded"));

    assertThat(available(walletId)).isEqualByComparingTo("997.50");
  }
}
