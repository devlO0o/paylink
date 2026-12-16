package com.paylink.paylink.billercatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillerLookup;
import com.paylink.paylink.contract.BillerRoute;
import com.paylink.paylink.contract.PaymentInputValidator;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Checks that the catalog rejects invalid fields and amounts before a bill is paid. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CatalogInputValidatorTest {

  private static final UUID ELECTROCO_SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a1");
  private static final UUID TOPUPNET_SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a3");

  @Autowired
  private PaymentInputValidator validator;

  @Autowired
  private BillerLookup lookup;

  @Test
  void acceptsAValidMeterAndAmount() {
    Map<String, String> input = Map.of("meterNumber", "123456");

    assertThatCode(() -> validator.validateInputs(ELECTROCO_SERVICE, input))
        .doesNotThrowAnyException();
    assertThatCode(() -> validator.validate(
        ELECTROCO_SERVICE, input, new BigDecimal("350.00")))
        .doesNotThrowAnyException();
  }

  @Test
  void topUpNetDoesNotSupportInquiry() {
    assertThat(lookup.find(TOPUPNET_SERVICE))
        .contains(new BillerRoute("TOPUPNET", true, false));
  }

  @Test
  void rejectsAnInvalidMeter() {
    assertThatThrownBy(() -> validator.validateInputs(
        ELECTROCO_SERVICE, Map.of("meterNumber", "123")))
        .isInstanceOfSatisfying(WalletException.class, error ->
            assertThat(error.getCode()).isEqualTo(ErrorCode.INVALID_INPUT));
  }

  @Test
  void rejectsAnAmountOutsideTheServiceLimits() {
    assertThatThrownBy(() -> validator.validate(
        ELECTROCO_SERVICE,
        Map.of("meterNumber", "123456"),
        new BigDecimal("10001.00")))
        .isInstanceOfSatisfying(WalletException.class, error ->
            assertThat(error.getCode()).isEqualTo(ErrorCode.INVALID_AMOUNT));
  }

  @Test
  void rejectsAnUnknownService() {
    assertThatThrownBy(() -> validator.validateInputs(
        UUID.randomUUID(), Map.of("meterNumber", "123456")))
        .isInstanceOfSatisfying(WalletException.class, error ->
            assertThat(error.getCode()).isEqualTo(ErrorCode.SERVICE_NOT_FOUND));
  }
}
