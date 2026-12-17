package com.paylink.paylink.notifications;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.RabbitTestConfiguration;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerCategory;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentUnknown;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.ServiceInfo;
import com.paylink.paylink.messaging.OutboxRelay;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Customers get an SMS and a push about a payment, with retries (FR-27, HC-05). */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=true")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RabbitTestConfiguration.class})
class NotificationTest {

  @Autowired
  private MockMvc mvc;

  @Autowired
  private WalletService wallets;

  @Autowired
  private ApplicationEventPublisher events;

  @Autowired
  private OutboxRelay relay;

  @Autowired
  private NotificationDispatcher dispatcher;

  @Autowired
  private JdbcTemplate jdbc;

  @MockitoBean
  private SmsSender sms;

  @MockitoBean
  private BillerGateway biller;

  @MockitoBean
  private ServiceCatalog catalog;

  @MockitoBean
  private Clock clock;

  private final Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
  private final String phone = UUID.randomUUID().toString().substring(0, 20);
  private UUID customerId;
  private UUID walletId;

  @BeforeEach
  void customerWithMoney() {
    when(clock.instant()).thenReturn(start);
    when(catalog.find(any())).thenReturn(
        Optional.of(new ServiceInfo(BillerCategory.ELECTRICITY, UUID.randomUUID())));
    billerAnswers(BillerResult.CONFIRMED, null);
    customerId = wallets.createCustomer("Sara", phone).getId();
    setPin(jdbc, customerId);
    walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
  }

  private void billerAnswers(BillerResult result, String reason) {
    when(biller.pay(any(), any(), any(), any()))
        .thenReturn(new BillerResponse(result, "EL-1", reason));
  }

  private ResultActions pay() throws Exception {
    return mvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"serviceId": "00000000-0000-0000-0000-0000000000a1",
             "inputValues": {"meterNumber": "123456"}, "amount": 350.00, "pin": "%s"}"""
            .formatted(PIN)));
  }

  private Map<String, Object> payment() {
    return jdbc.queryForMap("select id, reference, status from payment where customer_id = ?",
        customerId);
  }

  /** Events go through RabbitMQ, so wait until the messages of this customer are there. */
  private void sendDueAfter(Duration time) {
    relay.publishWaiting();
    await().until(() -> jdbc.queryForObject(
        "select count(*) from notification where customer_id = ?", Integer.class, customerId) == 2);
    when(clock.instant()).thenReturn(start.plus(time));
    dispatcher.sendDue();
  }

  private ResultActions messagesOf(Object paymentId, String role) throws Exception {
    return mvc.perform(get("/api/payments/" + paymentId + "/notifications")
        .with(user("test").roles(role)));
  }

  private void expect(ResultActions messages, String channel, String status, int attempts)
      throws Exception {
    String message = "$[?(@.channel == '" + channel + "')]";
    messages.andExpect(jsonPath(message + ".status").value(status))
        .andExpect(jsonPath(message + ".attempts").value(attempts));
  }

  @Test
  void completedPaymentSendsSmsAndPush() throws Exception {
    pay().andExpect(status().isOk());
    sendDueAfter(Duration.ZERO);

    ResultActions messages = messagesOf(payment().get("id"), "SUPPORT");
    expect(messages, "SMS", "SENT", 1);
    expect(messages, "PUSH", "SENT", 1);
    String text = "Your payment " + payment().get("reference") + " of 352.50 EGP is complete.";
    messages.andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].body").value(text))
        .andExpect(jsonPath("$[1].body").value(text));
    verify(sms).send(phone, text);

    sendDueAfter(Duration.ofHours(1));
    verify(sms, times(1)).send(eq(phone), anyString());
  }

  /** Hard case 5. */
  @Test
  void paymentCompletesWhileSmsIsDownAndTheSmsEndsUndelivered() throws Exception {
    doThrow(new IllegalStateException("SMS provider is down")).when(sms).send(any(), any());

    pay().andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));

    sendDueAfter(Duration.ZERO);
    sendDueAfter(Duration.ofSeconds(59));
    verify(sms, times(1)).send(eq(phone), anyString()); // not before the first minute is over
    sendDueAfter(Duration.ofMinutes(1));
    sendDueAfter(Duration.ofMinutes(5));
    expect(messagesOf(payment().get("id"), "SUPPORT"), "SMS", "PENDING", 3);
    sendDueAfter(Duration.ofMinutes(15));
    sendDueAfter(Duration.ofHours(1));

    verify(sms, times(4)).send(eq(phone), anyString()); // the first try and 3 retries
    ResultActions messages = messagesOf(payment().get("id"), "SUPPORT");
    expect(messages, "SMS", "UNDELIVERED", 4);
    expect(messages, "PUSH", "SENT", 1);
    messages.andExpect(jsonPath("$[?(@.channel == 'SMS')].lastError")
        .value("SMS provider is down"));
    assertThat(payment().get("status")).isEqualTo("COMPLETED");
    assertThat(wallets.getWallet(walletId).getAvailableBalance()).isEqualByComparingTo("647.50");
    assertThat(wallets.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("0");
  }

  @Test
  void retrySendsTheSmsWhenTheProviderIsBack() throws Exception {
    doThrow(new IllegalStateException("SMS provider is down")).when(sms).send(any(), any());
    pay().andExpect(status().isOk());
    sendDueAfter(Duration.ZERO);

    doNothing().when(sms).send(any(), any());
    sendDueAfter(Duration.ofMinutes(1));

    expect(messagesOf(payment().get("id"), "ADMIN"), "SMS", "SENT", 2);
  }

  /** The message part of hard case 3. */
  @Test
  void failedPaymentTellsTheReasonAndThatTheMoneyIsBack() throws Exception {
    billerAnswers(BillerResult.REFUSED, "amount is above the bill");
    pay().andExpect(status().is(422));
    sendDueAfter(Duration.ZERO);

    verify(sms).send(phone, "Your payment " + payment().get("reference")
        + " failed: amount is above the bill. 352.50 EGP is back in your wallet.");
  }

  @Test
  void unknownPaymentTellsThatTheMoneyStaysHeld() {
    events.publishEvent(new PaymentUnknown(UUID.randomUUID(), customerId, UUID.randomUUID(),
        "P-1", new BigDecimal("350.00"), new BigDecimal("352.50")));
    sendDueAfter(Duration.ZERO);

    verify(sms).send(phone, "Your payment P-1 is being processed. 352.50 EGP stays held until"
        + " the biller answers.");
  }

  @Test
  void sameEventTwiceSendsOneMessage() {
    PaymentCompleted event = new PaymentCompleted(UUID.randomUUID(), customerId,
        UUID.randomUUID(), "P-2", new BigDecimal("350.00"), new BigDecimal("352.50"));

    List.of(event, event).forEach(events::publishEvent);
    sendDueAfter(Duration.ZERO);

    verify(sms, times(1)).send(eq(phone), anyString());
  }

  @Test
  void onlySupportAndAdminSeeMessages() throws Exception {
    messagesOf(UUID.randomUUID(), "CUSTOMER").andExpect(status().isForbidden());
    messagesOf(UUID.randomUUID(), "AGENT").andExpect(status().isForbidden());
    messagesOf(UUID.randomUUID(), "ADMIN").andExpect(status().isOk());
  }
}
