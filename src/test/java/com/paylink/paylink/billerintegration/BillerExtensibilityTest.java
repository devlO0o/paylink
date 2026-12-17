package com.paylink.paylink.billerintegration;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Demonstrates HC-08 using an additional adapter and catalog configuration only. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, BillerExtensibilityTest.DemoConfiguration.class})
@Transactional
class BillerExtensibilityTest {

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private BillerGateway gateway;

  @Test
  void newBillerNeedsOnlyAdapterAndConfiguration() {
    UUID biller = UUID.randomUUID();
    UUID service = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO biller (id, code, name, adapter_key, active, created_at, updated_at)
        VALUES (?, 'DEMOCO', 'DemoCo', 'DEMOCO', true, now(), now())
        """, biller);
    jdbc.update("""
        INSERT INTO biller_service (id, biller_id, code, name, category,
            min_amount, max_amount, supports_inquiry, active)
        VALUES (?, ?, 'DEMO_BILL', 'Demo bill', 'INTERNET', 5.00, 10000.00, false, true)
        """, service, biller);

    BillerResponse response = gateway.pay(service, "P-DEMO",
        Map.of("accountNumber", "12345678"), new BigDecimal("50.00"));

    assertThat(response.result()).isEqualTo(BillerResult.CONFIRMED);
    assertThat(response.billerReference()).isEqualTo("DEMO-P-DEMO");
    assertThat(gateway.query(service, "P-DEMO")).isEqualTo(response);
  }

  /** Registers a new adapter without editing any existing production class. */
  @TestConfiguration(proxyBeanMethods = false)
  static class DemoConfiguration {

    @Bean
    BillerAdapter demoAdapter() {
      return new DemoAdapter();
    }
  }

  /** A test-only provider that implements the existing adapter contract. */
  private static final class DemoAdapter implements BillerAdapter {

    @Override
    public String key() {
      return "DEMOCO";
    }

    @Override
    public BillerResponse pay(String reference, Map<String, String> inputValues,
        BigDecimal amount) {
      if (!"12345678".equals(inputValues.get("accountNumber"))
          || new BigDecimal("50.00").compareTo(amount) != 0) {
        return new BillerResponse(BillerResult.REFUSED, null, "invalid demo payment");
      }
      return query(reference);
    }

    @Override
    public Optional<BillInquiry> inquire(Map<String, String> inputValues) {
      return Optional.empty();
    }

    @Override
    public BillerResponse query(String reference) {
      return new BillerResponse(BillerResult.CONFIRMED, "DEMO-" + reference, null);
    }
  }
}
