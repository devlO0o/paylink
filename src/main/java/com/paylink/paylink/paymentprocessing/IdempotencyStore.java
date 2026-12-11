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
  private final TransactionTemplate transaction;

  IdempotencyStore(PaymentRepository payments, IdempotencyKeyRepository keys,
      TransactionTemplate transaction) {
    this.payments = payments;
    this.keys = keys;
    this.transaction = transaction;
  }

  /**
   * Saves a new payment with its key, or returns the old payment if the key was used before.
   *
   * @throws IdempotencyConflictException if the key was used for a payment with different data
   */
  Payment saveOnce(Payment payment, String key) {
    Optional<Payment> old = findOld(payment, key);
    if (old.isPresent()) {
      return old.get();
    }
    try {
      return transaction.execute(status -> saveWithKey(payment, key));
    } catch (DataIntegrityViolationException e) {
      // another request saved the same key after our check, so the database refused ours
      return findOld(payment, key).orElseThrow(() -> e);
    }
  }

  private Payment saveWithKey(Payment payment, String key) {
    Payment saved = payments.save(payment);
    keys.save(new IdempotencyKey(saved.getWalletId(), key, saved.getId()));
    return saved;
  }

  private Optional<Payment> findOld(Payment payment, String key) {
    Optional<Payment> old = keys.findByWalletIdAndIdempotencyKey(payment.getWalletId(), key)
        .flatMap(used -> payments.findById(used.getPaymentId()));
    if (old.isPresent() && !old.get().hasSameDataAs(payment)) {
      throw new IdempotencyConflictException("the key was used for a different payment");
    }
    return old;
  }
}
