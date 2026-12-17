package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/** Checks callback authentication and final result mapping without changing payment state. */
class TopUpNetCallbackControllerTest {

  private static final String SECRET = "unit-test-secret";
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final TopUpNetCallbackController controller =
      new TopUpNetCallbackController(events, SECRET);

  @Test
  void signedSuccessPublishesFinalResult() throws GeneralSecurityException {
    byte[] body = body("success", "TN-1", "");
    assertThat(controller.receive(body, sign(body)).getStatusCode().value()).isEqualTo(204);
    verify(events).publishEvent(new BillerResultReceived("P-1",
        new BillerResponse(BillerResult.CONFIRMED, "TN-1", null)));
  }

  @Test
  void signedFailurePublishesRefusal() throws GeneralSecurityException {
    byte[] body = body("failed", "", "recharge refused.");
    assertThat(controller.receive(body, sign(body)).getStatusCode().value()).isEqualTo(204);
    verify(events).publishEvent(new BillerResultReceived("P-1",
        new BillerResponse(BillerResult.REFUSED, null, "recharge refused")));
  }

  @Test
  void invalidSignaturePublishesNothing() {
    byte[] body = body("success", "TN-1", "");
    assertThat(controller.receive(body, "0".repeat(64)).getStatusCode().value()).isEqualTo(401);
    verifyNoInteractions(events);
  }

  @Test
  void missingSignaturePublishesNothing() {
    assertThat(controller.receive(body("success", "TN-1", ""), null)
        .getStatusCode().value()).isEqualTo(401);
    verifyNoInteractions(events);
  }

  @Test
  void acceptedIsNotFinalCallback() throws GeneralSecurityException {
    byte[] body = body("accepted", "TN-1", "");
    assertThat(controller.receive(body, sign(body)).getStatusCode().value()).isEqualTo(400);
    verifyNoInteractions(events);
  }

  @Test
  void missingSecretFailsClosed() throws GeneralSecurityException {
    byte[] body = body("success", "TN-1", "");
    TopUpNetCallbackController unconfigured = new TopUpNetCallbackController(events, "");
    assertThat(unconfigured.receive(body, sign(body)).getStatusCode().value()).isEqualTo(401);
    verifyNoInteractions(events);
  }

  private static byte[] body(String status, String receipt, String reason) {
    return """
        {"reference":"P-1","status":"%s","billerReference":"%s","reason":"%s"}
        """.formatted(status, receipt, reason).getBytes(StandardCharsets.UTF_8);
  }

  private static String sign(byte[] body) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(body));
  }
}
