package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerResultReceived;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.FraudChain;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentInputValidator;
import com.paylink.paylink.contract.PaymentUnknown;
import com.paylink.paylink.contract.WalletLookup;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Takes a payment through all its steps. Each status change is saved in its own transaction, only
 * refuse and refund share one.
 */
@Service
class PaymentService {

  private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

  private final IdempotencyStore idempotency;
  private final PaymentRepository payments;
  private final PaymentStatusChangeRepository history;
  private final TransactionTemplate transaction;
  private final ApplicationEventPublisher events;
  private final WalletService wallets;
  private final WalletLookup walletLookup;
  private final PaymentInputValidator inputs;
  private final FeeCalculator fees;
  private final FraudChain fraudChain;
  private final BillerGateway billers;
  private final AuditLog audit;
  private final RetryPolicy retries;
  private final Clock clock;

  PaymentService(IdempotencyStore idempotency, PaymentRepository payments,
      PaymentStatusChangeRepository history, TransactionTemplate transaction,
      ApplicationEventPublisher events, WalletService wallets, WalletLookup walletLookup,
      PaymentInputValidator inputs, FeeCalculator fees, FraudChain fraudChain,
      BillerGateway billers, AuditLog audit, RetryPolicy retries, Clock clock) {
    this.idempotency = idempotency;
    this.payments = payments;
    this.history = history;
    this.transaction = transaction;
    this.events = events;
    this.wallets = wallets;
    this.walletLookup = walletLookup;
    this.inputs = inputs;
    this.fees = fees;
    this.fraudChain = fraudChain;
    this.billers = billers;
    this.audit = audit;
    this.retries = retries;
    this.clock = clock;
  }

  /**
   * Pays a bill, or returns the old payment without paying again if the key was used before.
   * The agent is null when the customer pays from the app.
   */
  Payment pay(UUID customerId, UUID agentId, PayBillRequest request, String key) {
    if (agentId != null) {
      // an unknown agent must stop here, not after the biller was paid
      walletLookup.agentWallet(agentId);
    }
    Payment payment = new Payment(customerId, walletLookup.customerWallet(customerId), agentId,
        request.serviceId(), request.inputValues(), request.amount());
    Optional<Payment> old = idempotency.findOld(payment, key);
    if (old.isPresent()) {
      return retried(old.get());
    }
    // a wrong meter number stops here, before anything is saved or held (AC-11-B)
    inputs.validate(payment.getServiceId(), payment.getInputValues(), payment.getBillAmount());

    BigDecimal fee = fees.calculate(payment.getServiceId(), payment.getBillAmount());
    payment.addFee(fee, payment.getAgentId() == null ? BigDecimal.ZERO : fees.commission(fee));

    SavedPayment saved = idempotency.saveOnce(payment, key);
    if (!saved.isNew()) {
      return retried(saved.payment());
    }
    return process(saved.payment(), request.pin());
  }

  private Payment retried(Payment old) {
    log.info("Payment {} was sent again with the same key", old.getReference());
    return old;
  }

  private Payment process(Payment payment, String pin) {
    try {
      // not inside a transaction of ours, because it saves the count of wrong tries itself
      wallets.checkPin(payment.getCustomerId(), pin);
    } catch (WalletException e) {
      return reject(payment, e.getMessage());
    }
    FraudResult fraud = fraudChain.check(payment.getCustomerId(), payment.getWalletId(),
        payment.getBillAmount(), payment.getTotalAmount());
    if (!fraud.passed()) {
      return reject(payment, fraud.reason());
    }
    try {
      changeStatus(payment, "holdFunds", null, p -> {
        p.holdFunds();
        wallets.hold(p.getWalletId(), p.getTotalAmount(), p.getId());
      });
    } catch (WalletException e) {
      return reject(payment, e.getMessage());
    }

    Payment sent = changeStatus(payment, "sendToBiller", null, Payment::sendToBiller);
    return handleAnswer(sent, callBiller(sent));
  }

  /** The biller sent its result later, maybe more than once (hard case 6). */
  @EventListener
  void lateResult(BillerResultReceived late) {
    Optional<Payment> payment = payments.findByReference(late.reference());
    if (payment.isEmpty()) {
      log.warn("Ignored a result for payment {}, there is no such payment", late.reference());
      auditIgnored(late.reference(), late.response(), "there is no such payment");
      return;
    }
    handleAnswer(payment.get(), late.response());
  }

  /** Does what the biller answered, or nothing if the payment already has its final result. */
  private Payment handleAnswer(Payment payment, BillerResponse answer) {
    try {
      return switch (answer.result()) {
        case CONFIRMED -> complete(payment, answer.billerReference());
        case REFUSED -> refund(payment, answer.reason());
        case TIMEOUT -> timeout(payment);
        case ACCEPTED_PENDING -> currentState(payment);
      };
    } catch (IllegalTransitionException e) {
      // another result was first, so this one must not move the money again
      log.warn("Ignored a result for payment {}: {}, {}", payment.getReference(), answer,
          e.getMessage());
      Payment current = currentState(payment);
      boolean opposite = current.getStatus() == PaymentStatus.COMPLETED
          ? answer.result() == BillerResult.REFUSED
          : answer.result() == BillerResult.CONFIRMED;
      if (opposite) {
        auditIgnored(current.getReference(), answer, "the payment is " + current.getStatus());
      }
      return current;
    }
  }

  /** Saves a result that does not fit our payment, so a person can look into it (AC-22-D). */
  private void auditIgnored(String reference, BillerResponse answer, String problem) {
    transaction.executeWithoutResult(tx -> audit.record(Actors.current(), "IGNORE_BILLER_RESULT",
        "PAYMENT", reference, "biller said " + answer.result() + " (biller reference "
            + answer.billerReference() + ") but " + problem, null, "REFUSED"));
  }

  private Payment currentState(Payment payment) {
    return payments.findById(payment.getId()).orElseThrow();
  }

  private BillerResponse callBiller(Payment payment) {
    try {
      return billers.pay(payment.getServiceId(), payment.getReference(),
          payment.getInputValues(), payment.getBillAmount());
    } catch (RuntimeException e) {
      // the biller may have taken the payment, so it is unknown and not failed
      log.error("Error while sending payment {} to the biller", payment.getReference(), e);
      return new BillerResponse(BillerResult.TIMEOUT, null, null);
    }
  }

  private Payment reject(Payment payment, String reason) {
    return changeStatus(payment, "reject", reason, p -> p.reject(reason));
  }

  private Payment complete(Payment payment, String billerReference) {
    // before the transaction, because in it a wallet must not be read before it is locked:
    // another payment could change it in between, and then this one fails
    UUID feeWallet = walletLookup.feeIncomeWallet();
    UUID agentWallet = payment.getAgentId() == null
        ? null : walletLookup.agentWallet(payment.getAgentId());
    Payment completed = changeStatus(payment, "confirm", null, p -> {
      p.confirm(billerReference);
      wallets.captureHold(p.getId());
      // the agent's commission comes out of the fee, and the wallet refuses to add 0
      BigDecimal feeIncome = p.getFeeAmount().subtract(p.getCommissionAmount());
      if (feeIncome.signum() > 0) {
        wallets.credit(feeWallet, feeIncome, "fee of " + p.getReference());
      }
      if (p.getCommissionAmount().signum() > 0) {
        wallets.credit(agentWallet, p.getCommissionAmount(), "commission of " + p.getReference());
      }
    });
    publish(new PaymentCompleted(completed.getId(), completed.getCustomerId(),
        completed.getServiceId(), completed.getReference(), completed.getBillAmount(),
        completed.getTotalAmount()));
    return completed;
  }

  private Payment refund(Payment payment, String reason) {
    // one transaction, so the payment is never left FAILED with the money still held
    Payment refunded = transaction.execute(tx -> {
      changeStatus(payment, "refuse", reason, p -> p.refuse(reason));
      return changeStatus(payment, "refund", reason, p -> {
        p.refund();
        wallets.releaseHold(p.getId());
      });
    });
    publish(new PaymentFailed(refunded.getId(), refunded.getCustomerId(),
        refunded.getServiceId(), refunded.getReference(), refunded.getBillAmount(),
        refunded.getTotalAmount(), reason));
    return refunded;
  }

  private Payment timeout(Payment payment) {
    Payment unknown = changeStatus(payment, "timeout", null, p -> {
      p.timeout();
      p.planFirstRetry(clock.instant(), retries.retryAfter());
    });
    publish(new PaymentUnknown(unknown.getId(), unknown.getCustomerId(),
        unknown.getServiceId(), unknown.getReference(), unknown.getBillAmount(),
        unknown.getTotalAmount()));
    return unknown;
  }

  /** The payment is already saved, so a listener that fails must not break it. */
  private void publish(Object event) {
    try {
      events.publishEvent(event);
    } catch (RuntimeException e) {
      log.error("A listener failed after {}", event, e);
    }
  }

  /** Changes the status, moves the money and adds the history row, all in one transaction. */
  private Payment changeStatus(Payment payment, String event, String reason,
      Consumer<Payment> change) {
    UUID id = payment.getId();
    return transaction.execute(tx -> {
      Payment current = payments.lockById(id).orElseThrow();
      PaymentStatus from = current.getStatus();
      change.accept(current);
      history.save(new PaymentStatusChange(id, from, current.getStatus(), event, reason));
      return current;
    });
  }
}
