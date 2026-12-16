
package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.accountsandwallet.WalletService;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.FraudChain;
import com.paylink.paylink.contract.FraudResult;
import com.paylink.paylink.contract.PaymentCompleted;
import com.paylink.paylink.contract.PaymentFailed;
import com.paylink.paylink.contract.PaymentUnknown;
import com.paylink.paylink.contract.ServiceCatalog;
import com.paylink.paylink.contract.WalletLookup;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Takes a payment through all its steps. Each status change is saved in its own transaction. */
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
  private final FeeCalculator fees;
  private final FraudChain fraudChain;
  private final ServiceCatalog catalog;
  private final BillerGateway billers;

  // shortcut: @Lazy lets the app start without the teammates' classes, remove when they are on main
  PaymentService(
      IdempotencyStore idempotency,
      PaymentRepository payments,
      PaymentStatusChangeRepository history,
      TransactionTemplate transaction,
      ApplicationEventPublisher events,
      WalletService wallets,
      @Lazy WalletLookup walletLookup,
      @Lazy FeeCalculator fees,
      @Lazy FraudChain fraudChain,
      @Lazy ServiceCatalog catalog,
      @Lazy BillerGateway billers) {
    this.idempotency = idempotency;
    this.payments = payments;
    this.history = history;
    this.transaction = transaction;
    this.events = events;
    this.wallets = wallets;
    this.walletLookup = walletLookup;
    this.fees = fees;
    this.fraudChain = fraudChain;
    this.catalog = catalog;
    this.billers = billers;
  }

  /** Pays a bill, or returns the old payment without paying again if the key was used before. */
  Payment pay(PayBillRequest request, String key) {
    Payment payment = newPayment(request);
    Optional<Payment> old = idempotency.findOld(payment, key);
    if (old.isPresent()) {
      return retried(old.get());
    }

    catalog.find(payment.getServiceId())
        .orElseThrow(() -> new WalletException(
            ErrorCode.SERVICE_NOT_FOUND, "service not found"));

    catalog.validateInputValues(
        payment.getServiceId(), payment.getInputValues())
        .ifPresent(reason -> {
          throw new WalletException(ErrorCode.INVALID_SERVICE, reason);
        });

    catalog.validateAmount(
        payment.getServiceId(), payment.getBillAmount())
        .ifPresent(reason -> {
          throw new WalletException(ErrorCode.INVALID_AMOUNT, reason);
        });

    BigDecimal fee = fees.calculate(payment.getServiceId(), payment.getBillAmount());
    payment.addFee(fee, payment.getAgentId() == null ? BigDecimal.ZERO : fees.commission(fee));

    SavedPayment saved = idempotency.saveOnce(payment, key);
    if (!saved.isNew()) {
      return retried(saved.payment());
    }
    return process(saved.payment());
  }

  private Payment newPayment(PayBillRequest request) {
    try {
      if (request.agentId() != null) {
        // an unknown agent must stop here, not after the biller was paid
        walletLookup.agentWallet(request.agentId());
      }
      return new Payment(request.customerId(), walletLookup.customerWallet(request.customerId()),
          request.agentId(), request.serviceId(), request.inputValues(), request.amount());
    } catch (WalletException e) {
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage(), e);
    }
  }

  private Payment retried(Payment old) {
    log.info("Payment {} was sent again with the same key", old.getReference());
    return old;
  }

  private Payment process(Payment payment) {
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
    BillerResponse answer = callBiller(sent);
    return switch (answer.result()) {
      case CONFIRMED -> complete(sent, answer.billerReference());
      case REFUSED -> refund(sent, answer.reason());
      case TIMEOUT -> timeout(sent);
      case ACCEPTED_PENDING -> sent;
    };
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
    Payment completed = changeStatus(payment, "confirm", null, p -> {
      p.confirm(billerReference);
      wallets.captureHold(p.getId());
      // the agent's commission comes out of the fee, and the wallet refuses to add 0
      BigDecimal feeIncome = p.getFeeAmount().subtract(p.getCommissionAmount());
      if (feeIncome.signum() > 0) {
        wallets.credit(walletLookup.feeIncomeWallet(), feeIncome, "fee of " + p.getReference());
      }
      if (p.getCommissionAmount().signum() > 0) {
        wallets.credit(walletLookup.agentWallet(p.getAgentId()), p.getCommissionAmount(),
            "commission of " + p.getReference());
      }
    });
    publish(new PaymentCompleted(completed.getId(), completed.getCustomerId(),
        completed.getServiceId(), completed.getReference(), completed.getBillAmount(),
        completed.getTotalAmount()));
    return completed;
  }

  private Payment refund(Payment payment, String reason) {
    changeStatus(payment, "refuse", reason, p -> p.refuse(reason));
    Payment refunded = changeStatus(payment, "refund", reason, p -> {
      p.refund();
      wallets.releaseHold(p.getId());
    });
    publish(new PaymentFailed(refunded.getId(), refunded.getCustomerId(),
        refunded.getServiceId(), refunded.getReference(), refunded.getBillAmount(),
        refunded.getTotalAmount(), reason));
    return refunded;
  }

  private Payment timeout(Payment payment) {
    Payment unknown = changeStatus(payment, "timeout", null, Payment::timeout);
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
      Payment current = payments.findById(id).orElseThrow();
      PaymentStatus from = current.getStatus();
      change.accept(current);
      history.save(new PaymentStatusChange(id, from, current.getStatus(), event, reason));
      return current;
    });
  }
}
