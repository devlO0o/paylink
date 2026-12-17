package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.AuditLog;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Day 2 account features: registration, login, PIN, upgrades, staff logins, restrictions. BCrypt
 * takes about 0.1 s, so it always runs before the short transaction that saves, never inside it.
 */
@Service
class AccountService {

  private static final Pattern EGYPT_MOBILE = Pattern.compile("01[0125]\\d{8}");
  private static final Pattern PIN = Pattern.compile("\\d{4}");
  private static final Pattern NATIONAL_ID = Pattern.compile("\\d{14}");
  // staff logins start with a letter, so they can never clash with a customer's phone
  private static final Pattern STAFF_LOGIN = Pattern.compile("[A-Za-z][A-Za-z0-9._-]{2,49}");
  private static final Set<Role> STAFF_ROLES = Set.of(Role.SUPPORT, Role.ADMIN, Role.FINANCE);
  private static final int MIN_PASSWORD = 8;

  private final WalletService wallets;
  private final OtpService otp;
  private final CustomerRepository customers;
  private final UserAccountRepository users;
  private final UpgradeRequestRepository upgrades;
  private final WalletRestrictionRepository restrictions;
  private final PasswordEncoder encoder;
  private final AuditLog audit;
  private final TransactionTemplate transaction;

  AccountService(WalletService wallets, OtpService otp, CustomerRepository customers,
      UserAccountRepository users, UpgradeRequestRepository upgrades,
      WalletRestrictionRepository restrictions, PasswordEncoder encoder, AuditLog audit,
      TransactionTemplate transaction) {
    this.wallets = wallets;
    this.otp = otp;
    this.customers = customers;
    this.users = users;
    this.upgrades = upgrades;
    this.restrictions = restrictions;
    this.encoder = encoder;
    this.audit = audit;
    this.transaction = transaction;
  }

  // ---------------------------------------------------------------- registration and login

  void sendRegistrationOtp(String phone) {
    requirePhone(phone);
    requireNewPhone(phone);
    otp.issue(phone, OtpPurpose.REGISTER);
  }

  /** FR-01: after a valid OTP, creates the customer, its wallet and its login together. */
  Customer register(String phone, String code, String name, String password) {
    requirePhone(phone);
    if (name == null || name.isBlank() || name.length() > 255) {
      throw new WalletException(ErrorCode.INVALID_NAME, "name is required (max 255 characters)");
    }
    requirePassword(password);
    requireNewPhone(phone);
    otp.verify(phone, OtpPurpose.REGISTER, code);
    String hash = encoder.encode(password);
    return transaction.execute(status -> {
      Customer customer = wallets.createCustomer(name.trim(), phone);
      users.save(new UserAccount(phone, hash, Role.CUSTOMER, customer.getId(), null));
      return customer;
    });
  }

  UserPrincipal authenticate(String login, String password) {
    UserAccount user = login == null ? null : users.findByLogin(login).orElse(null);
    if (user == null || password == null || !encoder.matches(password, user.getPasswordHash())) {
      throw new WalletException(ErrorCode.BAD_CREDENTIALS, "wrong login or password");
    }
    return new UserPrincipal(user.getId(), user.getLogin(), user.getRole(), user.getCustomerId(),
        user.getAgentId());
  }

  // ---------------------------------------------------------------- PIN (FR-02)

  void sendPinOtp(UUID customerId) {
    otp.issue(wallets.getCustomer(customerId).getPhone(), OtpPurpose.PIN);
  }

  void setPin(UUID customerId, String code, String pin) {
    if (pin == null || !PIN.matcher(pin).matches()) {
      throw new WalletException(ErrorCode.INVALID_PIN, "PIN must be exactly 4 digits");
    }
    Customer customer = wallets.getCustomer(customerId);
    otp.verify(customer.getPhone(), OtpPurpose.PIN, code);
    String hash = encoder.encode(pin);
    transaction.executeWithoutResult(status -> {
      customers.lockById(customerId).orElseThrow().setPinHash(hash);
      audit.record(Actors.current(), "SET_PIN", "CUSTOMER", customerId.toString(), null, null,
          "SUCCESS");
    });
  }

  // ---------------------------------------------------------------- upgrade (AC-02-C)

  @Transactional
  UpgradeRequest requestUpgrade(UUID customerId, String nationalId) {
    if (nationalId == null || !NATIONAL_ID.matcher(nationalId).matches()) {
      throw new WalletException(ErrorCode.INVALID_NATIONAL_ID, "national ID must be 14 digits");
    }
    if (wallets.getCustomer(customerId).getLevel() == VerificationLevel.VERIFIED) {
      throw new WalletException(ErrorCode.ALREADY_VERIFIED, "customer is already verified");
    }
    if (upgrades.existsByCustomerIdAndStatus(customerId, UpgradeStatus.PENDING)) {
      throw new WalletException(ErrorCode.UPGRADE_ALREADY_PENDING, "a request is already open");
    }
    UpgradeRequest request = upgrades.save(new UpgradeRequest(customerId, nationalId));
    audit.record(Actors.current(), "REQUEST_UPGRADE", "CUSTOMER", customerId.toString(),
        "request " + request.getId(), null, "SUCCESS");
    return request;
  }

  @Transactional(readOnly = true)
  List<UpgradeRequest> upgradeRequests(UpgradeStatus status) {
    return upgrades.findByStatusOrderByCreatedAtAsc(status);
  }

  @Transactional
  UpgradeRequest decideUpgrade(UUID requestId, boolean approve, String reason) {
    UpgradeRequest request = upgrades.findById(requestId).orElseThrow(
        () -> new WalletException(ErrorCode.UPGRADE_REQUEST_NOT_FOUND, "request not found"));
    if (request.getStatus() != UpgradeStatus.PENDING) {
      throw new WalletException(ErrorCode.UPGRADE_ALREADY_DECIDED, "request already decided");
    }
    if (!approve && (reason == null || reason.isBlank())) {
      throw new WalletException(ErrorCode.REASON_REQUIRED, "a rejection needs a reason");
    }
    if (approve) {
      wallets.getCustomer(request.getCustomerId()).upgradeToVerified();
    }
    request.decide(approve ? UpgradeStatus.APPROVED : UpgradeStatus.REJECTED, Actors.current(),
        reason);
    audit.record(Actors.current(), approve ? "APPROVE_UPGRADE" : "REJECT_UPGRADE", "CUSTOMER",
        request.getCustomerId().toString(), reason, null, "SUCCESS");
    return request;
  }

  // ---------------------------------------------------------------- staff and agent logins

  UserAccount createStaff(String login, String password, String role) {
    Role parsed = STAFF_ROLES.stream().filter(r -> r.name().equals(role)).findFirst()
        .orElseThrow(() -> new WalletException(ErrorCode.INVALID_ROLE,
            "role must be SUPPORT, ADMIN or FINANCE"));
    requireNewStaffLogin(login);
    requirePassword(password);
    String hash = encoder.encode(password);
    return transaction.execute(status -> {
      UserAccount user = users.save(new UserAccount(login, hash, parsed, null, null));
      audit.record(Actors.current(), "CREATE_USER", "USER", user.getId().toString(),
          parsed + " " + login, null, "SUCCESS");
      return user;
    });
  }

  UserAccount createAgentLogin(String shopName, String terminalId, String login,
      String password) {
    if (shopName == null || shopName.isBlank() || terminalId == null || terminalId.isBlank()) {
      throw new WalletException(ErrorCode.INVALID_AGENT, "shop name and terminal id are required");
    }
    requireNewStaffLogin(login);
    requirePassword(password);
    String hash = encoder.encode(password);
    return transaction.execute(status -> {
      Agent agent = wallets.createAgent(shopName.trim(), terminalId.trim());
      UserAccount user = users.save(new UserAccount(login, hash, Role.AGENT, null,
          agent.getId()));
      audit.record(Actors.current(), "CREATE_USER", "USER", user.getId().toString(),
          "AGENT " + login, null, "SUCCESS");
      return user;
    });
  }

  // ---------------------------------------------------------------- restrictions (FR-09)

  @Transactional
  WalletRestriction restrict(Role actorRole, String phone, String reason, String caseReference,
      Instant endsAt) {
    if (reason == null || reason.isBlank()) {
      throw new WalletException(ErrorCode.REASON_REQUIRED, "a reason is required");
    }
    if (caseReference == null || caseReference.isBlank()) {
      throw new WalletException(ErrorCode.CASE_REFERENCE_REQUIRED, "a case reference is required");
    }
    if (endsAt != null && !endsAt.isAfter(Instant.now())) {
      throw new WalletException(ErrorCode.INVALID_END_TIME, "end time must be in the future");
    }
    RestrictionReason kind = actorRole == Role.ADMIN
        ? RestrictionReason.ADMIN_FREEZE : RestrictionReason.SUPPORT_BLOCK;
    return wallets.restrict(walletOfPhone(phone), kind, reason.trim(), caseReference.trim(),
        endsAt);
  }

  @Transactional(readOnly = true)
  List<WalletRestriction> activeRestrictions(String phone) {
    return wallets.activeRestrictions(walletOfPhone(phone));
  }

  @Transactional
  void liftRestriction(Role actorRole, UUID restrictionId) {
    WalletRestriction restriction = restrictions.findById(restrictionId).orElseThrow(
        () -> new WalletException(ErrorCode.RESTRICTION_NOT_FOUND, "restriction not found"));
    if (actorRole != Role.ADMIN && restriction.getReason() != RestrictionReason.SUPPORT_BLOCK) {
      throw new WalletException(ErrorCode.RESTRICTION_LIFT_NOT_ALLOWED,
          "support can only lift support blocks");
    }
    wallets.liftRestriction(restrictionId);
  }

  // ---------------------------------------------------------------- wallet access (NFR-06)

  @Transactional(readOnly = true)
  Wallet ownedWallet(UserPrincipal user, UUID walletId) {
    Wallet wallet = wallets.getWallet(walletId);
    if (wallet.getWalletType() != WalletType.CUSTOMER
        || !wallet.getOwnerId().equals(user.customerId())) {
      throw new WalletException(ErrorCode.NOT_WALLET_OWNER, "not your wallet");
    }
    return wallet;
  }

  // ---------------------------------------------------------------- checks

  private UUID walletOfPhone(String phone) {
    Customer customer = phone == null ? null : customers.findByPhone(phone).orElse(null);
    if (customer == null) {
      throw new WalletException(ErrorCode.CUSTOMER_NOT_FOUND, "no customer with that phone");
    }
    return wallets.customerWallet(customer.getId());
  }

  private static void requirePhone(String phone) {
    if (phone == null || !EGYPT_MOBILE.matcher(phone).matches()) {
      throw new WalletException(ErrorCode.INVALID_PHONE,
          "phone must be 11 digits starting with 010, 011, 012 or 015");
    }
  }

  private void requireNewPhone(String phone) {
    if (customers.existsByPhone(phone) || users.existsByLogin(phone)) {
      throw new WalletException(ErrorCode.PHONE_ALREADY_REGISTERED, "phone is already registered");
    }
  }

  private void requireNewStaffLogin(String login) {
    if (login == null || !STAFF_LOGIN.matcher(login).matches()) {
      throw new WalletException(ErrorCode.INVALID_LOGIN,
          "login: 3-50 letters, digits, '.', '_' or '-', starting with a letter");
    }
    if (users.existsByLogin(login)) {
      throw new WalletException(ErrorCode.LOGIN_ALREADY_EXISTS, "login already exists");
    }
  }

  private static void requirePassword(String password) {
    if (password == null || password.length() < MIN_PASSWORD) {
      throw new WalletException(ErrorCode.INVALID_PASSWORD,
          "password needs at least " + MIN_PASSWORD + " characters");
    }
  }
}
