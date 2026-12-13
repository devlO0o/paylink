package com.paylink.paylink.accountsandwallet;

import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Registration with OTP (FR-01), profile, PIN (FR-02) and upgrade requests (AC-02-C). */
@RestController
@RequestMapping("/api/customers")
class CustomerController {

  private final AccountService accounts;
  private final WalletService wallets;

  CustomerController(AccountService accounts, WalletService wallets) {
    this.accounts = accounts;
    this.wallets = wallets;
  }

  record PhoneRequest(String phone) {
  }

  record RegisterRequest(String phone, String otp, String name, String password) {
  }

  record Registered(UUID customerId, UUID walletId, VerificationLevel level) {
  }

  record Profile(UUID customerId, String name, String phone, VerificationLevel level,
      UUID walletId, boolean pinSet) {
  }

  record PinRequest(String otp, String pin) {
  }

  record UpgradeBody(String nationalId) {
  }

  record UpgradeView(UUID id, UpgradeStatus status, Instant createdAt) {
  }

  @PostMapping("/register/otp")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void registrationOtp(@RequestBody PhoneRequest body) {
    accounts.sendRegistrationOtp(body.phone());
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  Registered register(@RequestBody RegisterRequest body) {
    Customer customer = accounts.register(body.phone(), body.otp(), body.name(), body.password());
    return new Registered(customer.getId(), wallets.customerWallet(customer.getId()),
        customer.getLevel());
  }

  @GetMapping("/me")
  Profile me(@AuthenticationPrincipal UserPrincipal user) {
    Customer customer = wallets.getCustomer(user.customerId());
    return new Profile(customer.getId(), customer.getName(), customer.getPhone(),
        customer.getLevel(), wallets.customerWallet(customer.getId()), customer.hasPin());
  }

  @PostMapping("/me/pin/otp")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void pinOtp(@AuthenticationPrincipal UserPrincipal user) {
    accounts.sendPinOtp(user.customerId());
  }

  @PutMapping("/me/pin")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void setPin(@AuthenticationPrincipal UserPrincipal user, @RequestBody PinRequest body) {
    accounts.setPin(user.customerId(), body.otp(), body.pin());
  }

  @PostMapping("/me/upgrade-requests")
  @ResponseStatus(HttpStatus.CREATED)
  UpgradeView requestUpgrade(@AuthenticationPrincipal UserPrincipal user,
      @RequestBody UpgradeBody body) {
    UpgradeRequest request = accounts.requestUpgrade(user.customerId(), body.nationalId());
    return new UpgradeView(request.getId(), request.getStatus(), request.getCreatedAt());
  }
}
