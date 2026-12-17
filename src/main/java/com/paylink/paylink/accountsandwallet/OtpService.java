package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.SmsSender;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One-time codes by SMS: 6 digits, valid 5 minutes, 3 wrong tries (FR-01, FR-02). BCrypt runs
 * while no database connection is held, so callers must not open a transaction around these.
 */
@Service
class OtpService {

  static final Duration VALID_FOR = Duration.ofMinutes(5);
  static final int MAX_TRIES = 3;

  private final SecureRandom random = new SecureRandom();
  private final OtpCodeRepository codes;
  private final PasswordEncoder encoder;
  private final SmsSender sms;
  private final TransactionTemplate tries;

  OtpService(OtpCodeRepository codes, PasswordEncoder encoder, SmsSender sms,
      TransactionTemplate transaction) {
    this.codes = codes;
    this.encoder = encoder;
    this.sms = sms;
    // its own transaction, so a counted try stays saved even if the caller's work rolls back
    this.tries = new TransactionTemplate(transaction.getTransactionManager());
    this.tries.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  void issue(String phone, OtpPurpose purpose) {
    String code = String.format("%06d", random.nextInt(1_000_000));
    String hash = encoder.encode(code);
    codes.save(new OtpCode(phone, purpose, hash, Instant.now().plus(VALID_FOR)));
    sms.send(phone, "Your PayLink code is " + code + ". It expires in 5 minutes.");
  }

  /** Uses the code up when it is right, and counts the try when it is wrong. */
  void verify(String phone, OtpPurpose purpose, String code) {
    OtpCode seen = codes.findFirstByPhoneAndPurposeOrderByCreatedAtDesc(phone, purpose)
        .orElseThrow(() -> new WalletException(ErrorCode.OTP_INVALID, "no code was sent"));
    if (!seen.isUsable(Instant.now(), MAX_TRIES)) {
      throw notUsable();
    }
    boolean right = code != null && encoder.matches(code, seen.getCodeHash());
    // the refusal is returned, not thrown, so the counted try is saved
    WalletException refusal = tries.execute(status -> {
      OtpCode otp = codes.lockById(seen.getId()).orElseThrow();
      if (!otp.isUsable(Instant.now(), MAX_TRIES)) {
        return notUsable();
      }
      if (!right) {
        otp.failedAttempt();
        return new WalletException(ErrorCode.OTP_INVALID, "wrong code");
      }
      otp.markUsed();
      return null;
    });
    if (refusal != null) {
      throw refusal;
    }
  }

  private static WalletException notUsable() {
    return new WalletException(ErrorCode.OTP_INVALID, "code expired or used; ask for a new one");
  }
}
