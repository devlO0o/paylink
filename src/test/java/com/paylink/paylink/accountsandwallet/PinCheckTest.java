package com.paylink.paylink.accountsandwallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.paylink.paylink.notifications.AuditRecord;
import com.paylink.paylink.notifications.AuditRecordRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** FR-16: the payment core checks the PIN; 3 wrong ones in a row lock it. */
class PinCheckTest extends ApiTestSupport {

  @Autowired
  private WalletService wallets;

  @Autowired
  private AccountService accounts;

  @Autowired
  private AuditRecordRepository auditRecords;

  @Autowired
  private TransactionTemplate transaction;

  private String phone;
  private UUID customerId;

  @BeforeEach
  void customerWithPin() {
    phone = newPhone();
    customerId = wallets.createCustomer("Sara", phone).getId();
    setPin("1234");
  }

  private void setPin(String pin) {
    accounts.sendPinOtp(customerId);
    accounts.setPin(customerId, sms.code(phone), pin);
  }

  private ErrorCode refusal(String pin) {
    return catchThrowableOfType(WalletException.class, () -> wallets.checkPin(customerId, pin))
        .getCode();
  }

  @Test
  void rightPinPassesAndResetsTheCount() {
    for (int round = 0; round < 2; round++) {
      assertThat(refusal("0000")).isEqualTo(ErrorCode.WRONG_PIN);
      assertThat(refusal(null)).isEqualTo(ErrorCode.WRONG_PIN);
      assertThatCode(() -> wallets.checkPin(customerId, "1234")).doesNotThrowAnyException();
    }
  }

  @Test
  void thirdWrongPinLocksUntilNewPinIsSet() {
    assertThat(refusal("0000")).isEqualTo(ErrorCode.WRONG_PIN);
    assertThat(refusal("0000")).isEqualTo(ErrorCode.WRONG_PIN);
    assertThat(refusal("0000")).isEqualTo(ErrorCode.PIN_LOCKED);
    assertThat(refusal("1234")).isEqualTo(ErrorCode.PIN_LOCKED);

    setPin("5678");
    assertThatCode(() -> wallets.checkPin(customerId, "5678")).doesNotThrowAnyException();
    assertThat(auditRecords.findByEntityId(customerId.toString()))
        .extracting(AuditRecord::getAction)
        .filteredOn(a -> a.endsWith("_PIN") && !a.equals("SET_PIN"))
        .containsExactlyInAnyOrder("WRONG_PIN", "WRONG_PIN", "WRONG_PIN", "LOCK_PIN");
  }

  @Test
  void customerWithoutPinGetsItsOwnError() {
    customerId = wallets.createCustomer("Omar", newPhone()).getId();

    assertThat(refusal("1234")).isEqualTo(ErrorCode.PIN_NOT_SET);
  }

  @Test
  void wrongTriesStayCountedWhenTheCallerRollsBack() {
    for (int i = 0; i < 3; i++) {
      transaction.executeWithoutResult(tx -> {
        refusal("0000");
        tx.setRollbackOnly();
      });
    }

    assertThat(refusal("1234")).isEqualTo(ErrorCode.PIN_LOCKED);
  }

  @Test
  void parallelGuessesAreAllCounted() throws Exception {
    List<Callable<ErrorCode>> guesses = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      guesses.add(() -> refusal("0000"));
    }
    List<ErrorCode> answers = new ArrayList<>();
    try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
      for (Future<ErrorCode> answer : pool.invokeAll(guesses)) {
        answers.add(answer.get());
      }
    }

    assertThat(answers).filteredOn(ErrorCode.WRONG_PIN::equals).hasSize(2);
    assertThat(answers).filteredOn(ErrorCode.PIN_LOCKED::equals).hasSize(6);
  }

  @Test
  void agentLoginCarriesTheAgentId() {
    String login = "agent" + UUID.randomUUID().toString().substring(0, 8);
    UserAccount agent = accounts.createAgentLogin("Corner Shop", "T-" + login, login, PASSWORD);

    UserPrincipal user = accounts.authenticate(login, PASSWORD);
    assertThat(user.agentId()).isNotNull().isEqualTo(agent.getAgentId());
    assertThat(user.customerId()).isNull();
  }
}
