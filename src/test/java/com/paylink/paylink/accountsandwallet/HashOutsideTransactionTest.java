package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Load test findings (17 Dec): BCrypt takes about 0.1 s, so it must never run while a database
 * connection is held, or a few busy requests use up the whole pool.
 */
class HashOutsideTransactionTest extends ApiTestSupport {

  @Autowired
  private WatchingEncoder encoder;

  @Autowired
  private AccountService accounts;

  @Autowired
  private WalletService wallets;

  @Autowired
  private CustomerRepository customers;

  /** Real BCrypt that notes every hash made while a transaction is open. */
  static class WatchingEncoder implements PasswordEncoder {
    private final PasswordEncoder bcrypt = new BCryptPasswordEncoder();
    final List<String> insideTransaction = new CopyOnWriteArrayList<>();

    @Override
    public String encode(CharSequence raw) {
      watch("encode");
      return bcrypt.encode(raw);
    }

    @Override
    public boolean matches(CharSequence raw, String hash) {
      watch("matches");
      return bcrypt.matches(raw, hash);
    }

    private void watch(String what) {
      if (TransactionSynchronizationManager.isActualTransactionActive()) {
        String caller = StackWalker.getInstance().walk(frames -> frames
            .map(f -> f.getClassName() + "." + f.getMethodName())
            .filter(name -> name.startsWith("com.paylink") && !name.contains("WatchingEncoder"))
            .findFirst().orElse("?"));
        insideTransaction.add(what + " in " + caller);
      }
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class WatchingEncoderConfig {
    @Bean
    @Primary
    WatchingEncoder watchingEncoder() {
      return new WatchingEncoder();
    }
  }

  @BeforeEach
  void forgetEarlierHashes() {
    encoder.insideTransaction.clear();
  }

  private Customer register(String phone) {
    accounts.sendRegistrationOtp(phone);
    return accounts.register(phone, sms.code(phone), "Sara", PASSWORD);
  }

  private void setPin(UUID customerId, String phone, String pin) {
    accounts.sendPinOtp(customerId);
    accounts.setPin(customerId, sms.code(phone), pin);
  }

  @Test
  void registrationLoginAndPinHashWithoutConnection() {
    String phone = newPhone();
    UUID customerId = register(phone).getId();
    accounts.authenticate(phone, PASSWORD);
    setPin(customerId, phone, "1234");
    wallets.checkPin(customerId, "1234");
    catchThrowableOfType(WalletException.class, () -> wallets.checkPin(customerId, "0000"));
    wallets.checkPin(customerId, "1234");

    assertThat(encoder.insideTransaction).isEmpty();
  }

  @Test
  void staffAndAgentLoginsHashWithoutConnection() {
    String id = UUID.randomUUID().toString().substring(0, 8);
    accounts.createStaff("support-" + id, PASSWORD, "SUPPORT");
    accounts.createAgentLogin("Shop " + id, "T-" + id, "agent-" + id, PASSWORD);

    assertThat(encoder.insideTransaction).isEmpty();
  }

  @Test
  void manyRegistrationsAtOnceDoNotWaitForEachOther() throws Exception {
    // more than the pool has connections: before the fix they waited for each other 30 seconds
    int people = 40;
    List<String> phones = new ArrayList<>();
    for (int i = 0; i < people; i++) {
      String phone = newPhone();
      accounts.sendRegistrationOtp(phone);
      phones.add(phone);
    }
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(people);
    List<Future<Customer>> results = new ArrayList<>();
    for (String phone : phones) {
      Callable<Customer> registration = () -> {
        start.await();
        return accounts.register(phone, sms.code(phone), "Sara", PASSWORD);
      };
      results.add(pool.submit(registration));
    }
    final long began = System.nanoTime();
    start.countDown();
    for (Future<Customer> result : results) {
      assertThat(result.get(60, TimeUnit.SECONDS).getId()).isNotNull();
    }
    pool.shutdown();

    assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - began)).isLessThan(20);
  }

  @Test
  void wrongPinsAtOnceAreAllCountedAndLockThePin() throws Exception {
    String phone = newPhone();
    UUID customerId = register(phone).getId();
    setPin(customerId, phone, "1234");
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(5);
    List<Future<ErrorCode>> results = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      results.add(pool.submit(() -> {
        start.await();
        return catchThrowableOfType(WalletException.class,
            () -> wallets.checkPin(customerId, "0000")).getCode();
      }));
    }
    start.countDown();
    List<ErrorCode> codes = new ArrayList<>();
    for (Future<ErrorCode> result : results) {
      codes.add(result.get(30, TimeUnit.SECONDS));
    }
    pool.shutdown();

    assertThat(codes).filteredOn(c -> c == ErrorCode.WRONG_PIN).hasSize(2);
    assertThat(codes).filteredOn(c -> c == ErrorCode.PIN_LOCKED).hasSize(3);
    assertThat(customers.findById(customerId).orElseThrow().getPinFailures()).isEqualTo(3);
    assertThat(catchThrowableOfType(WalletException.class,
        () -> wallets.checkPin(customerId, "1234")).getCode()).isEqualTo(ErrorCode.PIN_LOCKED);
  }
}
