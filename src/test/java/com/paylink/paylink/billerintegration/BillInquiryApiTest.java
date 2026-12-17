
package com.paylink.paylink.billerintegration;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.paylink.paylink.TestcontainersConfiguration;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.FeeCalculator;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** Tests the bill inquiry endpoint, including validation before the external biller call. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BillInquiryApiTest {

  private static final UUID ELECTROCO_SERVICE =
      UUID.fromString("00000000-0000-0000-0000-0000000000a1");

  @Autowired
  private MockMvc mvc;

  @MockitoBean
  private BillerGateway billers;

  @MockitoSpyBean
  private FeeCalculator fees;

  @Test
  void returnsBillFeeAndTotal() throws Exception {
    Map<String, String> input = Map.of("meterNumber", "123456");
    when(billers.inquire(ELECTROCO_SERVICE, input))
        .thenReturn(Optional.of(new BillInquiry(new BigDecimal("350.00"))));

    doReturn(new BigDecimal("2.50"))
        .when(fees).calculate(ELECTROCO_SERVICE, new BigDecimal("350.00"));

    mvc.perform(inquiry("123456"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.billAmount").value(350.00))
        .andExpect(jsonPath("$.fee").value(2.50))
        .andExpect(jsonPath("$.total").value(352.50));

    verify(billers).inquire(ELECTROCO_SERVICE, input);
    verify(fees).calculate(ELECTROCO_SERVICE, new BigDecimal("350.00"));
  }

  @Test
  void invalidMeterIsRejectedBeforeCallingTheBiller() throws Exception {
    mvc.perform(inquiry("123"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"));

    verifyNoInteractions(billers, fees);
  }

  @Test
  void unknownBillReturnsBillNotFound() throws Exception {
    when(billers.inquire(ELECTROCO_SERVICE, Map.of("meterNumber", "123456")))
        .thenReturn(Optional.empty());

    mvc.perform(inquiry("123456"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("BILL_NOT_FOUND"));

    verifyNoInteractions(fees);
  }

  @Test
  void amountOutsideTheServiceLimitsIsRejected() throws Exception {
    when(billers.inquire(ELECTROCO_SERVICE, Map.of("meterNumber", "123456")))
        .thenReturn(Optional.of(new BillInquiry(new BigDecimal("10001.00"))));

    mvc.perform(inquiry("123456"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));

    verifyNoInteractions(fees);
  }

  private org.springframework.test.web.servlet.RequestBuilder inquiry(String meterNumber) {
    return post("/api/bills/inquiry")
        .with(SecurityMockMvcRequestPostProcessors.user("sara").roles("CUSTOMER"))
        .with(SecurityMockMvcRequestPostProcessors.csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""
            {"serviceId": "%s", "inputValues": {"meterNumber": "%s"}}
            """.formatted(ELECTROCO_SERVICE, meterNumber));
  }
}
