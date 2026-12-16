package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Asks the biller once about an unknown payment. It only asks, it never pays again. */
record RequeryPaymentCommand(Payment payment, int attempt, BillerGateway billers,
    PaymentService service) implements RetryableCommand {

  private static final Logger log = LoggerFactory.getLogger(RequeryPaymentCommand.class);

  @Override
  public boolean execute() {
    BillerResponse answer = billers.query(payment.getServiceId(), payment.getReference());
    if (answer.result() != BillerResult.CONFIRMED && answer.result() != BillerResult.REFUSED) {
      return false;
    }
    // the same way as a late result, so the money can only move once
    service.lateResult(new BillerResultReceived(payment.getReference(), answer));
    return true;
  }

  @Override
  public void onExhausted() {
    log.warn("Payment {} has no result after {} tries, it waits for the reconciliation",
        payment.getReference(), attempt);
  }
}
