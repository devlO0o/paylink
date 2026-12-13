package com.paylink.paylink.fraudchecks;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin only: the payment limits (AC-29-B). */
@RestController
@RequestMapping("/api/admin/limits")
class PaymentLimitsController {

  private final PaymentLimitsService limits;

  PaymentLimitsController(PaymentLimitsService limits) {
    this.limits = limits;
  }

  @GetMapping
  LimitValues current() {
    return limits.current();
  }

  @PutMapping
  LimitValues change(@RequestBody LimitValues body) {
    return limits.change(body);
  }
}
