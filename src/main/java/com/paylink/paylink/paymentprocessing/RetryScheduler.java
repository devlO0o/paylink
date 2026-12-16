package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Looks after payments without a final result. It only asks the biller, it never pays again. */
// shortcut: two app instances would both ask, lock the rows before running more than one
// shortcut: asks about one payment at a time, use more threads if many payments are unknown
@Component
@EnableConfigurationProperties(RetryPolicy.class)
class RetryScheduler {

  private static final Logger log = LoggerFactory.getLogger(RetryScheduler.class);

  private final PaymentRepository payments;
  private final PaymentService service;
  private final BillerGateway billers;
  private final TransactionTemplate transaction;
  private final RetryPolicy policy;
  private final Duration billerTimeout;
  private final Clock clock;

  // @Lazy for the same reason as in PaymentService
  RetryScheduler(PaymentRepository payments, PaymentService service, @Lazy BillerGateway billers,
      TransactionTemplate transaction, RetryPolicy policy,
      @Value("${paylink.billers.timeout}") Duration billerTimeout, Clock clock) {
    this.payments = payments;
    this.service = service;
    this.billers = billers;
    this.transaction = transaction;
    this.policy = policy;
    this.billerTimeout = billerTimeout;
    this.clock = clock;
  }

  /** A payment that was sent but has no result in time becomes UNKNOWN (AC-21-B). */
  @Scheduled(initialDelayString = "${paylink.payments.poll}",
      fixedDelayString = "${paylink.payments.poll}")
  void markUnknown() {
    forEach(payments.findTop100ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAt(
            PaymentStatus.SENT_TO_BILLER, clock.instant().minus(billerTimeout)),
        payment -> service.lateResult(new BillerResultReceived(payment.getReference(),
            new BillerResponse(BillerResult.TIMEOUT, null, null))));
  }

  /** Asks the biller about the unknown payments whose time has come (AC-26-B). */
  @Scheduled(initialDelayString = "${paylink.payments.poll}",
      fixedDelayString = "${paylink.payments.poll}")
  void askAgain() {
    forEach(payments.findTop100ByStatusAndNextRetryAtLessThanEqualOrderByNextRetryAt(
        PaymentStatus.UNKNOWN, clock.instant()), this::retry);
  }

  private void retry(Payment due) {
    // saved before asking, so a crash or an error here never asks twice for the same time
    Payment payment = planNextRetry(due.getId());
    run(new RequeryPaymentCommand(payment, payment.getRetryCount(), billers, service));
  }

  private Payment planNextRetry(UUID paymentId) {
    return transaction.execute(tx -> {
      Payment payment = payments.lockById(paymentId).orElseThrow();
      payment.planNextRetry(policy.retryAfter());
      return payment;
    });
  }

  /** Runs any command, it does not know that this one asks a biller. */
  private void run(RetryableCommand command) {
    boolean finished = false;
    try {
      finished = command.execute();
    } finally {
      // in finally, because an error on the last try also means that no try is left
      if (!finished && command.attempt() == policy.maxAttempts()) {
        command.onExhausted();
      }
    }
  }

  /** An error in one payment must not stop the others. */
  private void forEach(List<Payment> due, Consumer<Payment> action) {
    for (Payment payment : due) {
      try {
        action.accept(payment);
      } catch (RuntimeException e) {
        log.error("Payment {} still has no result", payment.getReference(), e);
      }
    }
  }
}
