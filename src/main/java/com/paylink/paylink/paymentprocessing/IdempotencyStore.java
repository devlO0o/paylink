package com.paylink.paylink.paymentprocessing;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Makes sure one idempotency key creates only one payment (hard case 1). */
@Service
class IdempotencyStore {

  private final PaymentRepository payments;
  private final IdempotencyKeyRepository keys;
  private final PaymentStatusChangeRepository history;
  private final TransactionTemplate transaction;

  IdempotencyStore(PaymentRepository payments, IdempotencyKeyRepository keys,
      PaymentStatusChangeRepository history, TransactionTemplate transaction) {
    this.payments = payments;
    this.keys = keys;
    this.history = history;
    this.transaction = transaction;
  }

  /**
   * Finds the payment that already used this key.
   *
   * @throws IdempotencyConflictException if the key was used for a payment with different data
   */
  Optional<Payment> findOld(Payment payment, String key) {
    Optional<Payment> old = keys.findByWalletIdAndIdempotencyKey(payment.getWalletId(), key)
        .flatMap(used -> payments.findById(used.getPaymentId()));
    if (old.isPresent() && !old.get().hasSameDataAs(payment)) {
      throw new IdempotencyConflictException("the key was used for a different payment");
    }
    return old;
  }

  /** Saves a new payment with its key, or returns the old payment if the key was used before. */
  SavedPayment saveOnce(Payment payment, String key) {
    try {
      return new SavedPayment(transaction.execute(tx -> saveWithKey(payment, key)), true);
    } catch (DataIntegrityViolationException e) {
      // the database refused the key, so another request already used it
      return new SavedPayment(findOld(payment, key).orElseThrow(() -> e), false);
    }
  }

  private Payment saveWithKey(Payment payment, String key) {
    Payment saved = payments.save(payment);
    keys.save(new IdempotencyKey(saved.getWalletId(), key, saved.getId()));
    history.save(new PaymentStatusChange(saved.getId(), null, saved.getStatus(), "submit", null));
    return saved;
  }
}
