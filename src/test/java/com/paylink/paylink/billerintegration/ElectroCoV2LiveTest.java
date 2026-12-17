
package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Verifies the real signed V2 adapter against the Docker mock. */
@EnabledIfEnvironmentVariable(
    named = "ELECTROCO_LIVE_TEST", matches = "true")
class ElectroCoV2LiveTest {

  @Test
  void signedInquiryPaymentAndQueryWorkAgainstDocker() {
    String secret = System.getenv("ELECTROCO_SIGNING_SECRET");
    assertThat(secret).isNotBlank();

    BillerSettings settings = new BillerSettings(
        Duration.ofSeconds(10),
        new BillerSettings.Endpoint("http://localhost:9111"));

    ElectroCoAdapter adapter = new ElectroCoAdapter(settings, secret);

    Map<String, String> input = Map.of("meterNumber", "123456");

    Optional<BillInquiry> bill = adapter.inquire(input);

    assertThat(bill).isPresent();
    assertThat(bill.orElseThrow().billAmount())
        .isEqualByComparingTo("350.00");

    String reference = "V2-" + UUID.randomUUID();

    BillerResponse payment = adapter.pay(
        reference, input, new BigDecimal("350.00"));

    assertThat(payment.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(payment.billerReference()).isNotBlank();

    BillerResponse query = adapter.query(reference);

    assertThat(query.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(query.billerReference())
        .isEqualTo(payment.billerReference());
  }
}
