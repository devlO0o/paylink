package com.paylink.paylink.fraudchecks;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.notifications.AuditLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shows and changes the payment limits. A change applies from the next payment. */
@Service
class PaymentLimitsService {

  private final PaymentLimitsRepository limits;
  private final AuditLog audit;

  PaymentLimitsService(PaymentLimitsRepository limits, AuditLog audit) {
    this.limits = limits;
    this.audit = audit;
  }

  LimitValues current() {
    return limits.current().getValues();
  }

  @Transactional
  LimitValues change(LimitValues values) {
    if (!values.areValid()) {
      throw new WalletException(ErrorCode.INVALID_LIMITS, "send all 4 limits, above 0 with at"
          + " most 2 decimals; basic up to verified, minimum up to maximum");
    }
    PaymentLimits current = limits.current();
    String change = current.getValues() + " -> " + values;
    current.setValues(values);
    audit.record(Actors.current(), "CHANGE_LIMITS", "PAYMENT_LIMITS", "PAYMENT_LIMITS", change,
        null, "SUCCESS");
    return values;
  }
}
