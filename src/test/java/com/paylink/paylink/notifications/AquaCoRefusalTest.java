
package com.paylink.paylink.notifications;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.RabbitTestConfiguration;
import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.messaging.OutboxRelay;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies HC-03 through the real SOAP adapter, wallet and notification pipeline. */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=true")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RabbitTestConfiguration.class})
class AquaCoRefusalTest {

  private static final UUID SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a2");
  private static final String REASON = "payment amount exceeds the outstanding water bill";
  private static final AtomicInteger CALLS = new AtomicInteger();
  private static HttpServer server;

  @Autowired
  private MockMvc mvc;
  @Autowired
  private WalletService wallets;
  @Autowired
  private JdbcTemplate jdbc;
  @Autowired
  private OutboxRelay relay;
  @Autowired
  private NotificationDispatcher dispatcher;
  @MockitoBean
  private SmsSender sms;

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry registry) throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/soap", exchange -> {
      CALLS.incrementAndGet();
      exchange.getRequestBody().readAllBytes();
      byte[] reply = """
          <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/"
              xmlns:aq="urn:aquaco:billing:v1">
            <soap:Body><soap:Fault>
              <faultcode>soap:Client</faultcode><faultstring>Payment rejected</faultstring>
              <detail><aq:PaymentError><aq:Code>OVERPAYMENT</aq:Code></aq:PaymentError></detail>
            </soap:Fault></soap:Body>
          </soap:Envelope>
          """.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", "text/xml; charset=utf-8");
      exchange.sendResponseHeaders(500, reply.length);
      try (var out = exchange.getResponseBody()) {
        out.write(reply);
      }
    });
    server.start();
    registry.add("paylink.billers.aquaco.base-url",
        () -> "http://localhost:" + server.getAddress().getPort());
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.stop(0);
    }
  }

  @Test
  void waterBillRefusalRefundsMoneyAndSendsReason() throws Exception {
    String phone = UUID.randomUUID().toString().substring(0, 20);
    UUID customerId = wallets.createCustomer("Sara", phone).getId();
    setPin(jdbc, customerId);
    UUID walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);

    mvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"serviceId":"%s","inputValues":{"accountNumber":"12345678"},
             "amount":350.00,"pin":"%s"}
            """.formatted(SERVICE, PIN)))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.status").value("REFUNDED"));

    assertThat(CALLS.get()).isEqualTo(1);
    assertThat(wallets.getWallet(walletId).getAvailableBalance()).isEqualByComparingTo("1000");
    assertThat(wallets.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("0");

    String reference = jdbc.queryForObject("select reference from payment where wallet_id = ?",
        String.class, walletId);

    final BigDecimal total = jdbc.queryForObject(
        "select total_amount from payment where wallet_id = ?",
        BigDecimal.class, walletId);

    assertThat(jdbc.queryForList("select h.to_status from payment_status_history h"
        + " join payment p on p.id = h.payment_id where p.reference = ?",
        String.class, reference)).contains("FAILED", "REFUNDED");

    relay.publishWaiting();

    await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
        "select count(*) from notification where customer_id = ?", Integer.class, customerId)
        == 2);

    dispatcher.sendDue();

    verify(sms).send(phone, "Your payment " + reference + " failed: " + REASON + ". "
        + total.toPlainString() + " EGP is back in your wallet.");
  }
}
