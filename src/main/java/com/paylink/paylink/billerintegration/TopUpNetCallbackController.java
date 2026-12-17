package com.paylink.paylink.billerintegration;

import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** Authenticates final TopUpNet results and passes them to the payment core. */
@RestController
class TopUpNetCallbackController {

  private static final Logger log = LoggerFactory.getLogger(TopUpNetCallbackController.class);
  private final ApplicationEventPublisher events;
  private final String secret;
  private final JsonMapper json = new JsonMapper();

  TopUpNetCallbackController(ApplicationEventPublisher events,
      @Value("${paylink.billers.topupnet.callback-secret:}") String secret) {
    this.events = events;
    this.secret = secret;
  }

  @PostMapping(path = "/api/callbacks/topupnet", consumes = "application/json")
  ResponseEntity<Void> receive(@RequestBody byte[] body,
      @RequestHeader(value = "X-TopUpNet-Signature", required = false) String signature) {
    if (!validSignature(body, signature)) {
      log.warn("Rejected TopUpNet callback with missing or invalid signature");
      return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }
    Callback callback;
    try {
      callback = json.readValue(body, Callback.class);
    } catch (RuntimeException e) {
      return ResponseEntity.badRequest().build();
    }
    if (callback == null || blank(callback.reference())) {
      return ResponseEntity.badRequest().build();
    }
    BillerResponse response = finalAnswer(callback);
    if (response == null) {
      return ResponseEntity.badRequest().build();
    }
    events.publishEvent(new BillerResultReceived(callback.reference(), response));
    return ResponseEntity.noContent().build();
  }

  private boolean validSignature(byte[] body, String signature) {
    if (secret.isBlank() || signature == null || signature.length() != 64) {
      return false;
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature));
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      return false;
    }
  }

  private static BillerResponse finalAnswer(Callback callback) {
    if ("success".equals(callback.status()) && !blank(callback.billerReference())) {
      return new BillerResponse(BillerResult.CONFIRMED, callback.billerReference(), null);
    }
    if ("failed".equals(callback.status()) && !blank(callback.reason())) {
      String reason = callback.reason().strip().replaceFirst("[.]+$", "").strip();
      if (!reason.isEmpty()) {
        return new BillerResponse(BillerResult.REFUSED, null, reason);
      }
    }
    return null;
  }

  private static boolean blank(String value) {
    return value == null || value.isBlank();
  }

  /** Final result supplied by the TopUpNet mock. */
  record Callback(String reference, String status, String billerReference, String reason) {
  }
}
