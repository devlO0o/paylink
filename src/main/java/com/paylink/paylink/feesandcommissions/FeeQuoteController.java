package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Shows the fee before the customer pays. For customers and agents. */
@RestController
class FeeQuoteController {

  private final FeeService fees;

  FeeQuoteController(FeeService fees) {
    this.fees = fees;
  }

  @GetMapping("/api/fees/quote")
  FeeQuote quote(@RequestParam UUID serviceId, @RequestParam BigDecimal amount) {
    return fees.quote(serviceId, amount);
  }
}
