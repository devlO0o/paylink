package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.SmsSender;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** One-time codes by SMS: 6 digits, valid 5 minutes, 3 wrong tries (FR-01, FR-02). */
@Service
class OtpService {

  static final Duration VALID_FOR = Duration.ofMinutes(5);
  static final int MAX_TRIES = 3;

  private final SecureRandom random = new SecureRandom();
  private final OtpCodeRepository codes;
  private final PasswordEncoder encoder;
  private final SmsSender sms;

  OtpService(OtpCodeRepository codes, PasswordEncoder encoder, SmsSender sms) {
    this.codes = codes;
    this.encoder = encoder;
    this.sms = sms;
  }

  @Transactional
  void issue(String phone, OtpPurpose purpose) {
    String code = String.format("%06d", random.nextInt(1_000_000));
    codes.save(new OtpCode(phone, purpose, encoder.encode(code), Instant.now().plus(VALID_FOR)));
    sms.send(phone, "Your PayLink code is " + code + ". It expires in 5 minutes.");
  }

  // Own transaction that commits even when it throws, so a wrong try is counted
  // although the caller's work rolls back.
  @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = WalletException.class)
  void verify(String phone, OtpPurpose purpose, String code) {
    OtpCode otp = codes.findFirstByPhoneAndPurposeOrderByCreatedAtDesc(phone, purpose)
        .orElseThrow(() -> new WalletException(ErrorCode.OTP_INVALID, "no code was sent"));
    if (!otp.isUsable(Instant.now(), MAX_TRIES)) {
      throw new WalletException(ErrorCode.OTP_INVALID, "code expired or used; ask for a new one");
    }
    if (code == null || !encoder.matches(code, otp.getCodeHash())) {
      otp.failedAttempt();
      throw new WalletException(ErrorCode.OTP_INVALID, "wrong code");
    }
    otp.markUsed();
  }
}
