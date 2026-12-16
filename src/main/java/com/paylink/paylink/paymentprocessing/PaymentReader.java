package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.Role;
import com.paylink.paylink.accountsandwallet.UserPrincipal;
import com.paylink.paylink.notifications.AuditLog;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Shows saved payments to the users who may see them. It never changes a payment. */
@Service
class PaymentReader {

  private final PaymentRepository payments;
  private final PaymentStatusChangeRepository history;
  private final AuditLog audit;

  PaymentReader(PaymentRepository payments, PaymentStatusChangeRepository history,
      AuditLog audit) {
    this.payments = payments;
    this.history = history;
    this.audit = audit;
  }

  /** Support reads any payment, a customer only their own. For others it is not found. */
  PaymentResult byId(UserPrincipal user, UUID id) {
    return payments.findById(id)
        .filter(p -> user.role() == Role.SUPPORT || p.getCustomerId().equals(user.customerId()))
        .map(PaymentResult::of)
        .orElseThrow(PaymentReader::notFound);
  }

  /** Only for support: the payment with its full history. The search is audited (AC-28-C). */
  @Transactional
  PaymentDetails byReference(UserPrincipal user, String reference) {
    if (user.role() != Role.SUPPORT) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "your role cannot do this");
    }
    Payment payment = payments.findByReference(reference).orElseThrow(PaymentReader::notFound);
    audit.record(Actors.current(), "VIEW_PAYMENT", "PAYMENT", reference, null, null, "SUCCESS");
    List<PaymentDetails.StatusChange> changes =
        history.findByPaymentIdOrderByChangedAt(payment.getId()).stream()
            .map(PaymentStatusChange::toView).toList();
    return new PaymentDetails(PaymentResult.of(payment), changes);
  }

  private static ResponseStatusException notFound() {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, "payment not found");
  }
}
