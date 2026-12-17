package com.paylink.paylink.paymentprocessing;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Many customers pay at the same moment, so all the fees go to the same wallets together. The
 * wallets, fees and fraud checks are the real ones, only the biller is fake.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SimultaneousPaymentsTest {

  private static final int CUSTOMERS = 20;
  // the electricity service of the real catalog, its fee is 2.50
  private static final UUID ELECTRICITY = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

  @Autowired
  private PaymentService service;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  @MockitoBean
  private BillerGateway biller;

  private BigDecimal feesBefore;

  /** The biller answers only when all the customers are there, so they complete together. */
  @BeforeEach
  void billerAnswersEveryoneTogether() {
    CyclicBarrier everyone = new CyclicBarrier(CUSTOMERS);
    when(biller.pay(any(), any(), any(), any())).thenAnswer(call -> {
      everyone.await(30, TimeUnit.SECONDS);
      return new BillerResponse(BillerResult.CONFIRMED, "EL-1", null);
    });
    feesBefore = balance(wallets.feeIncomeWallet());
  }

  @Test
  void everyFeeReachesTheFeeWallet() throws Exception {
    everyCustomerPays(null);

    assertThat(feesEarned()).isEqualByComparingTo("50.00"); // 20 x 2.50
  }

  @Test
  void everyCommissionReachesTheSameAgent() throws Exception {
    UUID agentId = wallets.createAgent("Shop", UUID.randomUUID().toString()).getId();

    everyCustomerPays(agentId);

    assertThat(balance(wallets.agentWallet(agentId))).isEqualByComparingTo("20.00"); // 20 x 1.00
    assertThat(feesEarned()).isEqualByComparingTo("30.00"); // 20 x 1.50
  }

  private void everyCustomerPays(UUID agentId) throws Exception {
    List<UUID> customers = new ArrayList<>();
    for (int i = 0; i < CUSTOMERS; i++) {
      customers.add(customerWithMoney());
    }
    List<String> results = new ArrayList<>();
    try (ExecutorService pool = Executors.newFixedThreadPool(CUSTOMERS)) {
      List<Future<String>> payments = customers.stream()
          .map(id -> pool.submit(() -> pay(id, agentId))).toList();
      for (Future<String> payment : payments) {
        results.add(payment.get(60, TimeUnit.SECONDS));
      }
    }

    assertThat(results).hasSize(CUSTOMERS).containsOnly("COMPLETED");
    for (UUID id : customers) {
      assertThat(balance(wallets.customerWallet(id))).isEqualByComparingTo("647.50");
    }
  }

  /** The status, or the error, so a failed test shows how many payments had which error. */
  private String pay(UUID customerId, UUID agentId) {
    PayBillRequest request = new PayBillRequest(null, ELECTRICITY,
        Map.of("meterNumber", "123456"), new BigDecimal("350.00"), PIN);
    try {
      return service.pay(customerId, agentId, request, UUID.randomUUID().toString())
          .getStatus().name();
    } catch (RuntimeException e) {
      return e.getClass().getSimpleName();
    }
  }

  private UUID customerWithMoney() {
    UUID id = wallets.createCustomer("Sara", UUID.randomUUID().toString().substring(0, 20))
        .getId();
    setPin(jdbc, id);
    wallets.topUp(wallets.customerWallet(id), new BigDecimal("1000.00"), TopUpSource.CARD);
    return id;
  }

  private BigDecimal feesEarned() {
    return balance(wallets.feeIncomeWallet()).subtract(feesBefore);
  }

  private BigDecimal balance(UUID walletId) {
    return wallets.getWallet(walletId).getAvailableBalance();
  }
}
