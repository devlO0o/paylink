package com.paylink.paylink.billerintegration;

import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerResponse;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/** Hides the protocol of one biller. A new biller needs only a new adapter and configuration. */
interface BillerAdapter {

  /** The key that a biller of the catalog has in its adapter_key column. */
  String key();

  BillerResponse pay(String reference, Map<String, String> inputValues, BigDecimal amount);

  Optional<BillInquiry> inquire(Map<String, String> inputValues);

  BillerResponse query(String reference);
}
