package com.paylink.paylink.billerintegration;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse;

/**
 * Talks to ElectroCo: REST with JSON, fast, confirms at once. The field names, the units and the
 * error codes of ElectroCo stay in this class, so a new version of its API changes only this
 * class and the configuration.
 */
@Component
class ElectroCoAdapter implements BillerAdapter {

  static final String KEY = "ELECTROCO";

  private static final Logger log = LoggerFactory.getLogger(ElectroCoAdapter.class);
  private static final BillerResponse NOT_SURE =
      new BillerResponse(BillerResult.TIMEOUT, null, null);
  /** The only error codes that are a clear "no"; anything else is not sure. */
  private static final Map<String, String> REASONS = Map.of(
      "INVALID_METER", "the meter number is not known to ElectroCo",
      "NOT_ACCEPTED", "ElectroCo did not accept the payment");

  private final RestClient client;

  ElectroCoAdapter(BillerSettings settings) {
    HttpClient http = HttpClient.newBuilder().connectTimeout(settings.timeout()).build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(settings.timeout());
    this.client = RestClient.builder()
        .baseUrl(settings.electroco().baseUrl())
        .requestFactory(factory)
        .build();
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
          .body(new PayRequest(reference, meter, amount))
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
      if (reply != null && "PAID".equals(reply.status())) {
        return new BillerResponse(BillerResult.CONFIRMED, reply.receipt(), null);
      }
    } else if (status.is4xxClientError()) {
      ErrorReply error = response.bodyTo(ErrorReply.class);
      if (error != null && REASONS.containsKey(error.error())) {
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
      if (bill != null && bill.amountDue() != null) {
        return Optional.of(new BillInquiry(bill.amountDue()));
      }
    } else if (status.value() == 404) {
      return Optional.empty();
    }
    throw new WalletException(ErrorCode.BILLER_UNAVAILABLE, "ElectroCo cannot answer now");
  }

  /** What ElectroCo wants for a payment. */
  record PayRequest(String reference, String meterNumber, BigDecimal amount) {
  }

  /** What ElectroCo answers to a payment. */
  record PayReply(String status, String receipt) {
  }

  /** What ElectroCo answers to a bill inquiry. */
  record BillReply(String meterNumber, BigDecimal amountDue) {
  }

  /** What ElectroCo answers when it says no. */
  record ErrorReply(String error) {
  }
}
