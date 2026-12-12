package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.AuditLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the first Admin ("admin") when none exists. The password comes from the
 * PAYLINK_ADMIN_PASSWORD environment variable; without it the app does not start.
 */
@Component
class AdminBootstrap implements ApplicationRunner {

  static final String LOGIN = "admin";

  private final UserAccountRepository users;
  private final PasswordEncoder encoder;
  private final AuditLog audit;
  private final String password;

  AdminBootstrap(UserAccountRepository users, PasswordEncoder encoder, AuditLog audit,
      @Value("${paylink.admin.password}") String password) {
    this.users = users;
    this.encoder = encoder;
    this.audit = audit;
    this.password = password;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (password.length() < 8) {
      throw new IllegalStateException("PAYLINK_ADMIN_PASSWORD needs at least 8 characters");
    }
    if (!users.existsByRole(Role.ADMIN)) {
      UserAccount admin = users.save(new UserAccount(LOGIN, encoder.encode(password), Role.ADMIN,
          null, null));
      audit.record(AuditLog.SYSTEM, "CREATE_USER", "USER", admin.getId().toString(),
          "first ADMIN " + LOGIN, null, "SUCCESS");
    }
  }
}
