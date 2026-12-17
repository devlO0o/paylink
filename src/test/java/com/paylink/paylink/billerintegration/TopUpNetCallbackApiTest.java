package com.paylink.paylink.billerintegration;

import static com.paylink.paylink.LoginAndPin.PIN;
import static com.paylink.paylink.LoginAndPin.customer;
import static com.paylink.paylink.LoginAndPin.setPin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.TopUpSource;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Tests signed HTTP callbacks through security, payment processing and the real wallet. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "paylink.billers.topupnet.callback-secret=callback-test-only")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class TopUpNetCallbackApiTest {

  private static final String SECRET = "callback-test-only";
  private static final UUID SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a3");

  @LocalServerPort
  private int port;
  @Autowired
  private MockMvc mvc;
  @Autowired
  private WalletService wallets;
  @Autowired
  private JdbcTemplate jdbc;
  @MockitoBean
  private BillerGateway billers;

  @Test
  void duplicateSignedCallbackChargesOnlyOnce(CapturedOutput output) throws Exception {
    UUID customerId = wallets.createCustomer("Sara", UUID.randomUUID().toString()
        .substring(0, 20)).getId();
    setPin(jdbc, customerId);
    UUID walletId = wallets.customerWallet(customerId);
    wallets.topUp(walletId, new BigDecimal("1000.00"), TopUpSource.CARD);
    when(billers.pay(any(), any(), any(), any()))
        .thenReturn(new BillerResponse(BillerResult.TIMEOUT, null, null));

    mvc.perform(post("/api/payments").with(customer(customerId)).with(csrf())
        .header("Idempotency-Key", UUID.randomUUID().toString())
        .contentType(MediaType.APPLICATION_JSON).content("""
            {"serviceId":"%s","inputValues":{"phoneNumber":"01012345678"},
             "amount":50.00,"pin":"%s"}
            """.formatted(SERVICE, PIN)))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("UNKNOWN"));

    String reference = jdbc.queryForObject("select reference from payment where wallet_id = ?",
        String.class, walletId);
    assertThat(wallets.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("51.00");
    byte[] body = """
        {"reference":"%s","status":"success","billerReference":"TN-1","reason":""}
        """.formatted(reference).getBytes(StandardCharsets.UTF_8);

    assertThat(callback(body, "0".repeat(64))).isEqualTo(401);
    assertThat(paymentStatus(reference)).isEqualTo("UNKNOWN");
    assertThat(wallets.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("51.00");

    assertThat(callback(body, sign(body))).isEqualTo(204);
    assertThat(paymentStatus(reference)).isEqualTo("COMPLETED");
    assertThat(callback(body, sign(body))).isEqualTo(204);

    assertThat(paymentStatus(reference)).isEqualTo("COMPLETED");
    assertThat(wallets.getWallet(walletId).getAvailableBalance()).isEqualByComparingTo("949.00");
    assertThat(wallets.getWallet(walletId).getHeldBalance()).isEqualByComparingTo("0.00");
    assertThat(jdbc.queryForList("select h.to_status from payment_status_history h"
        + " join payment p on p.id = h.payment_id where p.reference = ?",
        String.class, reference)).containsOnlyOnce("COMPLETED");
    assertThat(output.getAll()).contains("Ignored a result for payment " + reference);
    verify(billers, times(1)).pay(any(), any(), any(), any());
  }

  private String paymentStatus(String reference) {
    return jdbc.queryForObject("select status from payment where reference = ?",
        String.class, reference);
  }

  private int callback(byte[] body, String signature) throws Exception {
    HttpRequest request = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/callbacks/topupnet"))
        .header("Content-Type", "application/json")
        .header("X-TopUpNet-Signature", signature)
        .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
  }

  private static String sign(byte[] body) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(body));
  }
}
