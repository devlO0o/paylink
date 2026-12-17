package com.paylink.paylink.billerintegration;

import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/** Talks to TopUpNet without treating an initial acknowledgment as a final payment. */
@Component
class TopUpNetAdapter implements BillerAdapter {

  static final String KEY = "TOPUPNET";
  private static final Logger log = LoggerFactory.getLogger(TopUpNetAdapter.class);
  private static final BillerResponse NOT_SURE =
      new BillerResponse(BillerResult.TIMEOUT, null, null);
  private final RestClient client;

  @Autowired
  TopUpNetAdapter(BillerSettings settings,
      @Value("${paylink.billers.topupnet.base-url:http://localhost:9103}") String baseUrl) {
    this(baseUrl, settings.timeout());
  }

  TopUpNetAdapter(String baseUrl, Duration timeout) {
    HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(timeout);
    client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public BillerResponse pay(String reference, Map<String, String> inputValues,
      BigDecimal amount) {
    String phone = inputValues == null ? null : inputValues.get("phoneNumber");
    if (phone == null || phone.isBlank()) {
      return new BillerResponse(BillerResult.REFUSED, null, "the mobile number is missing");
    }
    try {
      return client.post().uri("/payments")
          .contentType(MediaType.APPLICATION_JSON)
          .body(new PayRequest(reference, phone, amount))
          .exchange((request, response) -> answer(response, true));
    } catch (RuntimeException e) {
      log.warn("TopUpNet gave no clear answer for {}: {}", reference, e.toString());
      return NOT_SURE;
    }
  }

  @Override
  public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
    return Optional.empty();
  }

  @Override
  public BillerResponse query(String reference) {
    try {
      return client.get().uri("/payments/{reference}", reference)
          .exchange((request, response) -> answer(response, false));
    } catch (RuntimeException e) {
      log.warn("TopUpNet query gave no clear answer for {}: {}", reference, e.toString());
      return NOT_SURE;
    }
  }

  private static BillerResponse answer(ConvertibleClientHttpResponse response, boolean initial)
      throws IOException {
    if (!response.getStatusCode().is2xxSuccessful()) {
      return NOT_SURE;
    }
    PayReply reply = response.bodyTo(PayReply.class);
    if (reply == null || reply.status() == null) {
      return NOT_SURE;
    }
    if ("accepted".equals(reply.status())) {
      return initial ? new BillerResponse(BillerResult.ACCEPTED_PENDING,
          reply.billerReference(), null) : NOT_SURE;
    }
    if ("success".equals(reply.status()) && reply.billerReference() != null
        && !reply.billerReference().isBlank()) {
      return new BillerResponse(BillerResult.CONFIRMED, reply.billerReference(), null);
    }
    if ("failed".equals(reply.status()) && reply.reason() != null && !reply.reason().isBlank()) {
      String reason = reply.reason().strip().replaceFirst("[.]+$", "").strip();
      if (!reason.isEmpty()) {
        return new BillerResponse(BillerResult.REFUSED, null, reason);
      }
    }
    return NOT_SURE;
  }

  /** The JSON request for a mobile recharge. */
  record PayRequest(String reference, String phoneNumber, BigDecimal amount) {
  }

  /** The acknowledgment or final result returned by TopUpNet. */
  record PayReply(String status, String billerReference, String reason) {
  }
}
