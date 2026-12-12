package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.AuditLog;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Who is acting, for audit records (AC-08-C): the logged-in user, else SYSTEM. */
public final class Actors {

  private Actors() {
  }

  /** The actor to pass to AuditLog.record. */
  public static String current() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null && auth.getPrincipal() instanceof UserPrincipal user
        ? "USER:" + user.id() : AuditLog.SYSTEM;
  }
}
