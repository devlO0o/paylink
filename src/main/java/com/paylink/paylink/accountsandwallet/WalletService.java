package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.contract.CustomerContacts;
import com.paylink.paylink.contract.WalletLookup;
import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Public interface of the Accounts and Wallet module (module overview diagram). Each money change
 * locks the wallet row, updates its stored balance, appends a ledger entry and writes an audit
 * record, all in one transaction.
 */
@Service
public class WalletService implements WalletLookup, CustomerContacts {

  private static final String WALLET = "WALLET";
  private static final int MAX_WRONG_PINS = 3;

  private final CustomerRepository customers;
  private final AgentRepository agents;
  private final WalletRepository wallets;
  private final LedgerEntryRepository ledger;
  private final WalletRestrictionRepository restrictions;
  private final AuditLog audit;
  private final PasswordEncoder encoder;
  private final TransactionTemplate tries;

  WalletService(CustomerRepository customers, AgentRepository agents, WalletRepository wallets,
      LedgerEntryRepository ledger, WalletRestrictionRepository restrictions, AuditLog audit,
      PasswordEncoder encoder, TransactionTemplate transaction) {
    this.customers = customers;
    this.agents = agents;
    this.wallets = wallets;
    this.ledger = ledger;
    this.restrictions = restrictions;
    this.audit = audit;
    this.encoder = encoder;
    // its own transaction, so a counted try stays saved even if the caller's work rolls back
    this.tries = new TransactionTemplate(transaction.getTransactionManager());
    this.tries.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** Creates a BASIC customer and their empty wallet. Day 2 registration calls this after OTP. */
  @Transactional
  public Customer createCustomer(String name, String phone) {
    if (customers.existsByPhone(phone)) {
      throw new WalletException(ErrorCode.PHONE_ALREADY_REGISTERED, "phone is already registered");
    }
    Customer customer = customers.save(new Customer(name, phone));
    Wallet wallet = wallets.save(new Wallet(WalletType.CUSTOMER, customer.getId()));
    audit.record(Actors.current(), "CREATE_CUSTOMER", "CUSTOMER", customer.getId().toString(),
        "wallet " + wallet.getId(), null, "SUCCESS");
    return customer;
  }

  /** Creates an agent and their empty wallet. */
  @Transactional
  public Agent createAgent(String shopName, String terminalId) {
    if (agents.existsByTerminalId(terminalId)) {
      throw new WalletException(ErrorCode.TERMINAL_ALREADY_REGISTERED,
          "terminal is already registered");
    }
    Agent agent = agents.save(new Agent(shopName, terminalId));
    Wallet wallet = wallets.save(new Wallet(WalletType.AGENT, agent.getId()));
    audit.record(Actors.current(), "CREATE_AGENT", "AGENT", agent.getId().toString(),
        "wallet " + wallet.getId(), null, "SUCCESS");
    return agent;
  }

  /** Customer data, including the verification level the fraud chain needs. */
  @Transactional(readOnly = true)
  public Customer getCustomer(UUID customerId) {
    return customers.findById(customerId).orElseThrow(
        () -> new WalletException(ErrorCode.CUSTOMER_NOT_FOUND, "customer not found"));
  }

  @Override
  @Transactional(readOnly = true)
  public String phoneOf(UUID customerId) {
    return getCustomer(customerId).getPhone();
  }

  /**
   * Checks the customer's payment PIN (FR-16); returns normally when it is right. The 3rd wrong PIN
   * in a row locks it until the customer sets a new one. BCrypt runs while no database
   * connection is held (load test, 17 Dec), so the caller must not open a transaction around it.
   *
   * @throws WalletException CUSTOMER_NOT_FOUND, PIN_NOT_SET, PIN_LOCKED or WRONG_PIN
   */
  public void checkPin(UUID customerId, String pin) {
    Customer seen = customers.findById(customerId).orElseThrow(
        () -> new WalletException(ErrorCode.CUSTOMER_NOT_FOUND, "customer not found"));
    if (!seen.hasPin()) {
      throw new WalletException(ErrorCode.PIN_NOT_SET, "set a payment PIN first");
    }
    if (seen.getPinFailures() >= MAX_WRONG_PINS) {
      throw pinLocked();
    }
    boolean right = pin != null && encoder.matches(pin, seen.getPinHash());
    if (right && seen.getPinFailures() == 0) {
      return;
    }
    // the refusal is returned, not thrown, so the counted try is saved
    WalletException refusal = tries.execute(
        status -> countPinTry(customerId, seen.getPinHash(), right));
    if (refusal != null) {
      throw refusal;
    }
  }

  private WalletException countPinTry(UUID customerId, String checkedHash, boolean right) {
    Customer customer = customers.lockById(customerId).orElseThrow();
    if (!Objects.equals(customer.getPinHash(), checkedHash)) {
      return new WalletException(ErrorCode.WRONG_PIN, "the PIN was just changed; try again");
    }
    if (customer.getPinFailures() >= MAX_WRONG_PINS) {
      return pinLocked();
    }
    if (right) {
      customer.setPinFailures(0);
      return null;
    }
    customer.setPinFailures(customer.getPinFailures() + 1);
    auditPin("WRONG_PIN", customerId);
    if (customer.getPinFailures() >= MAX_WRONG_PINS) {
      auditPin("LOCK_PIN", customerId);
      return pinLocked();
    }
    return new WalletException(ErrorCode.WRONG_PIN, "wrong PIN");
  }

  private void auditPin(String action, UUID customerId) {
    audit.record(Actors.current(), action, "CUSTOMER", customerId.toString(), null, null,
        "REFUSED");
  }

  private static WalletException pinLocked() {
    return new WalletException(ErrorCode.PIN_LOCKED, "PIN is locked; set a new one to unlock it");
  }

  @Override
  @Transactional(readOnly = true)
  public UUID customerWallet(UUID customerId) {
    return walletOf(WalletType.CUSTOMER, customerId);
  }

  @Override
  @Transactional(readOnly = true)
  public UUID agentWallet(UUID agentId) {
    return walletOf(WalletType.AGENT, agentId);
  }

  @Override
  @Transactional(readOnly = true)
  public UUID feeIncomeWallet() {
    return wallets.findBySystemCode("FEE_INCOME").orElseThrow(this::walletNotFound).getId();
  }

  private UUID walletOf(WalletType type, UUID ownerId) {
    return wallets.findByWalletTypeAndOwnerId(type, ownerId)
        .orElseThrow(this::walletNotFound).getId();
  }

  /** One page of a wallet's ledger, newest first (FR-08). */
  @Transactional(readOnly = true)
  Page<LedgerEntry> history(UUID walletId, int page, int size) {
    return ledger.findByWalletId(walletId,
        PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
  }

  /** Active restrictions on a wallet. */
  @Transactional(readOnly = true)
  List<WalletRestriction> activeRestrictions(UUID walletId) {
    return restrictions.findActive(walletId, Instant.now());
  }

  /** Current wallet state (stored balances). */
  @Transactional(readOnly = true)
  public Wallet getWallet(UUID walletId) {
    return wallets.findById(walletId).orElseThrow(this::walletNotFound);
  }

  /** Adds money to a customer wallet right away (instant top-up for now). */
  @Transactional
  public void topUp(UUID walletId, BigDecimal amount, TopUpSource source) {
    topUp(walletId, amount, source.name());
  }

  /** The same with a longer reason in the ledger, for example which agent took the cash. */
  @Transactional
  void topUp(UUID walletId, BigDecimal amount, String reason) {
    requireValidAmount(amount);
    Wallet wallet = lock(walletId);
    if (wallet.getWalletType() != WalletType.CUSTOMER) {
      throw new WalletException(ErrorCode.TOP_UP_NOT_ALLOWED, "only customer wallets take top-ups");
    }
    wallet.addAvailable(amount);
    post(wallet, EntryType.TOP_UP, amount, null, reason, "TOP_UP");
  }

  /**
   * Moves the full bill plus fee from available to held (AC-17-B). The wallet row stays locked
   * until the transaction ends, so two payments at once cannot both take the same money (HC-04).
   *
   * @throws WalletException WALLET_RESTRICTED, DUPLICATE_HOLD or INSUFFICIENT_FUNDS
   */
  @Transactional
  public void hold(UUID walletId, BigDecimal amount, UUID paymentId) {
    requireValidAmount(amount);
    Wallet wallet = lock(walletId);
    if (restrictions.isRestricted(walletId, Instant.now())) {
      throw new WalletException(ErrorCode.WALLET_RESTRICTED, "wallet is restricted");
    }
    if (!ledger.findByPaymentId(paymentId).isEmpty()) {
      throw new WalletException(ErrorCode.DUPLICATE_HOLD, "payment already has a hold");
    }
    if (wallet.getAvailableBalance().compareTo(amount) < 0) {
      throw new WalletException(ErrorCode.INSUFFICIENT_FUNDS, "insufficient funds");
    }
    wallet.moveAvailableToHeld(amount);
    post(wallet, EntryType.HOLD, amount, paymentId, "hold", "HOLD");
  }

  /** Turns the hold into the final charge. A repeated call does nothing. */
  @Transactional
  public void captureHold(UUID paymentId) {
    closeHold(paymentId, EntryType.CAPTURE);
  }

  /** Gives the held money back (the Failed to Refunded step). A repeated call does nothing. */
  @Transactional
  public void releaseHold(UUID paymentId) {
    closeHold(paymentId, EntryType.RELEASE);
  }

  /**
   * Adds money to an agent or system wallet. The ledger type follows the wallet: SYSTEM gets
   * FEE_INCOME, AGENT gets COMMISSION; customer wallets are refused (use {@link #topUp}).
   */
  @Transactional
  public void credit(UUID walletId, BigDecimal amount, String reason) {
    requireValidAmount(amount);
    Wallet wallet = lock(walletId);
    EntryType type = switch (wallet.getWalletType()) {
      case SYSTEM -> EntryType.FEE_INCOME;
      case AGENT -> EntryType.COMMISSION;
      case CUSTOMER -> throw new WalletException(ErrorCode.CREDIT_NOT_ALLOWED,
          "customer wallets are credited by top-up or hold release");
    };
    wallet.addAvailable(amount);
    post(wallet, type, amount, null, reason, "CREDIT");
  }

  /** Freezes or blocks a wallet until {@code endsAt}, or until lifted when it is null. */
  @Transactional
  public WalletRestriction restrict(UUID walletId, RestrictionReason reason, String note,
      String caseReference, Instant endsAt) {
    getWallet(walletId);
    WalletRestriction restriction = restrictions.save(
        new WalletRestriction(walletId, reason, note, caseReference, endsAt, Actors.current()));
    audit.record(Actors.current(), "RESTRICT_WALLET", WALLET, walletId.toString(),
        reason + (note == null ? "" : ": " + note)
            + (caseReference == null ? "" : " (case " + caseReference + ")"), null, "SUCCESS");
    return restriction;
  }

  /** Lifts a restriction early. */
  @Transactional
  public void liftRestriction(UUID restrictionId) {
    WalletRestriction restriction = restrictions.findById(restrictionId).orElseThrow(
        () -> new WalletException(ErrorCode.RESTRICTION_NOT_FOUND, "restriction not found"));
    if (restriction.getLiftedAt() != null) {
      return; // already lifted: a repeat changes nothing
    }
    restriction.lift();
    audit.record(Actors.current(), "LIFT_RESTRICTION", WALLET,
        restriction.getWalletId().toString(), restriction.getReason().name(), null, "SUCCESS");
  }

  /** True while the wallet has an active restriction. */
  @Transactional(readOnly = true)
  public boolean isRestricted(UUID walletId) {
    return restrictions.isRestricted(walletId, Instant.now());
  }

  private void closeHold(UUID paymentId, EntryType closing) {
    List<LedgerEntry> entries = ledger.findByPaymentId(paymentId);
    LedgerEntry hold = entries.stream().filter(e -> e.getType() == EntryType.HOLD).findFirst()
        .orElseThrow(() -> new WalletException(ErrorCode.HOLD_NOT_FOUND, "no hold for payment"));
    Wallet wallet = lock(hold.getWalletId());
    // read again after the lock: a parallel call may have closed the hold meanwhile
    Optional<EntryType> closedBy = ledger.findByPaymentId(paymentId).stream()
        .map(LedgerEntry::getType)
        .filter(t -> t == EntryType.CAPTURE || t == EntryType.RELEASE)
        .findFirst();
    if (closedBy.isPresent()) {
      if (closedBy.get() == closing) {
        return;
      }
      throw closedBy.get() == EntryType.CAPTURE
          ? new WalletException(ErrorCode.HOLD_ALREADY_CAPTURED, "hold was already captured")
          : new WalletException(ErrorCode.HOLD_ALREADY_RELEASED, "hold was already released");
    }
    if (closing == EntryType.CAPTURE) {
      wallet.removeHeld(hold.getAmount());
    } else {
      wallet.moveHeldToAvailable(hold.getAmount());
    }
    post(wallet, closing, hold.getAmount(), paymentId, closing.name().toLowerCase(),
        closing.name());
  }

  private void post(Wallet wallet, EntryType type, BigDecimal amount, UUID paymentId,
      String reason, String action) {
    ledger.save(new LedgerEntry(wallet.getId(), type, amount, paymentId, reason));
    audit.record(Actors.current(), action, WALLET, wallet.getId().toString(),
        paymentId == null ? reason : "payment " + paymentId, amount, "SUCCESS");
  }

  private Wallet lock(UUID walletId) {
    return wallets.lockById(walletId).orElseThrow(this::walletNotFound);
  }

  private WalletException walletNotFound() {
    return new WalletException(ErrorCode.WALLET_NOT_FOUND, "wallet not found");
  }

  private static void requireValidAmount(BigDecimal amount) {
    if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
      throw new WalletException(ErrorCode.INVALID_AMOUNT,
          "amount must be positive with at most 2 decimals");
    }
  }
}
