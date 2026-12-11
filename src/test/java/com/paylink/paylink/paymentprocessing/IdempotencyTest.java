package com.paylink.paylink.paymentprocessing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.WalletService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** Hard case 1: the app sends the same payment twice. Runs against a real Postgres. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class IdempotencyTest {

  private static final String KEY = "K-001";
  private static final UUID ELECTRICITY = UUID.randomUUID();
  private static final UUID WATER = UUID.randomUUID();

  @Autowired
  private IdempotencyStore store;

  @Autowired
  private WalletService wallets;

  @Autowired
  private JdbcTemplate jdbc;

  private UUID customerId;
  private UUID walletId;

  @BeforeEach
  void newCustomer() {
    String phone = UUID.randomUUID().toString().substring(0, 20);
    customerId = wallets.createCustomer("Sara", phone).getId();
    walletId = jdbc.queryForObject("select id from wallet where owner_id = ?", UUID.class,
        customerId);
  }

  private Payment payment(UUID serviceId, String meter, String amount) {
    return new Payment(customerId, walletId, null, serviceId, Map.of("meterNumber", meter),
        new BigDecimal(amount));
  }

  private int paymentsInWallet() {
    return jdbc.queryForObject("select count(*) from payment where wallet_id = ?", Integer.class,
        walletId);
  }

  @Test
  void sameKeyWithSameDataReturnsTheOldPayment() {
    Payment first = store.saveOnce(payment(ELECTRICITY, "123", "350.00"), KEY);
    Payment second = store.saveOnce(payment(ELECTRICITY, "123", "350"), KEY);

    assertThat(second.getId()).isEqualTo(first.getId());
    assertThat(second.getStatus()).isEqualTo(PaymentStatus.INITIATED);
    assertThat(paymentsInWallet()).isEqualTo(1);
  }

  @Test
  void sameKeyWithDifferentDataIsRejected() {
    store.saveOnce(payment(ELECTRICITY, "123", "350.00"), KEY);

    List<Payment> different = List.of(
        payment(ELECTRICITY, "123", "400.00"),
        payment(WATER, "123", "350.00"),
        payment(ELECTRICITY, "999", "350.00"));

    for (Payment other : different) {
      assertThatThrownBy(() -> store.saveOnce(other, KEY))
          .isInstanceOf(IdempotencyConflictException.class);
    }
    assertThat(paymentsInWallet()).isEqualTo(1);
  }

  @Test
  void requestsAtTheSameMomentMakeOnePayment() throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(10);
    Callable<UUID> request = () -> {
      start.await();
      return store.saveOnce(payment(ELECTRICITY, "123", "350.00"), KEY).getId();
    };
    List<Future<UUID>> results = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      results.add(pool.submit(request));
    }
    start.countDown();
    List<UUID> paymentIds = new ArrayList<>();
    for (Future<UUID> result : results) {
      paymentIds.add(result.get());
    }
    pool.shutdown();

    assertThat(paymentIds).hasSize(10).containsOnly(paymentIds.getFirst());
    assertThat(paymentsInWallet()).isEqualTo(1);
  }

  @Test
  void sameKeyInAnotherWalletIsAnotherPayment() {
    Payment first = store.saveOnce(payment(ELECTRICITY, "123", "350.00"), KEY);
    newCustomer();
    Payment second = store.saveOnce(payment(ELECTRICITY, "123", "350.00"), KEY);

    assertThat(second.getId()).isNotEqualTo(first.getId());
  }
}
