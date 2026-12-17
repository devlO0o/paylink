package com.paylink.paylink.billerintegration;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/** Translates PayLink's payment contract into the signed ElectroCo version two API. */
@Component
class ElectroCoAdapter implements BillerAdapter {

  static final String KEY = "ELECTROCO";
  private static final Logger log = LoggerFactory.getLogger(ElectroCoAdapter.class);
  private static final BillerResponse NOT_SURE =
      new BillerResponse(BillerResult.TIMEOUT, null, null);
  private static final Map<String, String> REASONS = Map.of(
      "INVALID_METER", "the meter number is not known to ElectroCo",
      "NOT_ACCEPTED", "ElectroCo did not accept the payment");

  private final RestClient client;

  @Autowired
  ElectroCoAdapter(BillerSettings settings,
      @Value("${paylink.billers.electroco.signing-secret:}") String secret) {
    HttpClient http = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(settings.timeout());
    this.client = RestClient.builder()
        .baseUrl(settings.electroco().baseUrl())
        .requestFactory(factory)
        .requestInterceptor((request, body, execution) -> {
          String path = request.getURI().getRawPath();
          String query = request.getURI().getRawQuery();
          String target = query == null ? path : path + "?" + query;
          request.getHeaders().set("X-ElectroCo-Signature",
              sign(secret, request.getMethod().name(), target, body));
          return execution.execute(request, body);
        })
        .build();
  }

  private static String sign(String secret, String method, String target, byte[] body) {
    if (secret.isBlank()) {
      throw new IllegalStateException("ElectroCo signing secret is not configured");
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      mac.update((method + "\n" + target + "\n").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(mac.doFinal(body));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot sign ElectroCo request", e);
    }
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public BillerResponse pay(String reference, Map<String, String> inputValues,
      BigDecimal amount) {
    String meter = inputValues.get("meterNumber");
    if (meter == null || meter.isBlank()) {
      return new BillerResponse(BillerResult.REFUSED, null, "the meter number is missing");
    }
    try {
      return client.post()
          .uri("/payments")
          .contentType(MediaType.APPLICATION_JSON)
          .body(new PayRequest(reference, meter, amount.movePointRight(2).longValueExact()))
          .exchange((request, response) -> paymentAnswer(response));
    } catch (RuntimeException e) {
      log.warn("ElectroCo gave no clear answer to payment {}: {}", reference, e.toString());
      return NOT_SURE;
    }
  }

  @Override
  public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
    String meter = inputValues.get("meterNumber");
    if (meter == null || meter.isBlank()) {
      throw new WalletException(ErrorCode.INVALID_SERVICE, "send the meter number");
    }
    try {
      return client.get()
          .uri("/bills/{meter}", meter)
          .exchange((request, response) -> billAnswer(response));
    } catch (WalletException e) {
      throw e;
    } catch (RuntimeException e) {
      log.warn("ElectroCo gave no answer to the inquiry: {}", e.toString());
      throw new WalletException(ErrorCode.BILLER_UNAVAILABLE, "ElectroCo cannot answer now");
    }
  }

  @Override
  public BillerResponse query(String reference) {
    try {
      return client.get()
          .uri("/payments/{reference}", reference)
          .exchange((request, response) -> paymentAnswer(response));
    } catch (RuntimeException e) {
      log.warn("ElectroCo gave no clear answer about {}: {}", reference, e.toString());
      return NOT_SURE;
    }
  }

  private static BillerResponse paymentAnswer(ConvertibleClientHttpResponse response)
      throws IOException {
    HttpStatusCode status = response.getStatusCode();
    if (status.is2xxSuccessful()) {
      PayReply reply = response.bodyTo(PayReply.class);
      if (reply != null && "PAID".equals(reply.status())
          && reply.receipt() != null && !reply.receipt().isBlank()) {
        return new BillerResponse(BillerResult.CONFIRMED, reply.receipt(), null);
      }
    } else if (status.value() == 422) {
      ErrorReply error = response.bodyTo(ErrorReply.class);
      if (error != null && error.error() != null && REASONS.containsKey(error.error())) {
        return new BillerResponse(BillerResult.REFUSED, null, REASONS.get(error.error()));
      }
    }
    return NOT_SURE;
  }

  private static Optional<BillInquiry> billAnswer(ConvertibleClientHttpResponse response)
      throws IOException {
    HttpStatusCode status = response.getStatusCode();
    if (status.is2xxSuccessful()) {
      BillReply bill = response.bodyTo(BillReply.class);
      if (bill != null && bill.amountDue() != null && bill.amountDue() > 0) {
        return Optional.of(new BillInquiry(BigDecimal.valueOf(bill.amountDue(), 2)));
      }
    } else if (status.value() == 404) {
      return Optional.empty();
    }
    throw new WalletException(ErrorCode.BILLER_UNAVAILABLE, "ElectroCo cannot answer now");
  }

  /** The version two payment payload, with an integer number of piasters. */
  record PayRequest(@JsonProperty("payment_ref") String reference,
      @JsonProperty("meter_id") String meterNumber,
      @JsonProperty("amount_piasters") long amount) {
  }

  /** The provider's payment confirmation. */
  record PayReply(String status, @JsonProperty("receipt_id") String receipt) {
  }

  /** The provider's outstanding bill in piasters. */
  record BillReply(@JsonProperty("meter_id") String meterNumber,
      @JsonProperty("amount_due_piasters") Long amountDue) {
  }

  /** A provider error response. */
  record ErrorReply(String error) {
  }
}
