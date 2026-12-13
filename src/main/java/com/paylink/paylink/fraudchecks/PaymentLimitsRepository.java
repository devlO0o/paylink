package com.paylink.paylink.fraudchecks;

import org.springframework.data.jpa.repository.JpaRepository;

interface PaymentLimitsRepository extends JpaRepository<PaymentLimits, Integer> {

  default PaymentLimits current() {
    return findById(PaymentLimits.ONLY_ID).orElseThrow();
  }
}
