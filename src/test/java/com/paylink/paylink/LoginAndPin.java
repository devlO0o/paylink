package com.paylink.paylink;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;

import com.paylink.paylink.accountsandwallet.Role;
import com.paylink.paylink.accountsandwallet.UserPrincipal;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Real logged-in users and a payment PIN, for the tests that pay through the endpoint. */
public final class LoginAndPin {

  public static final String PIN = "1234";
  private static final String PIN_HASH = new BCryptPasswordEncoder().encode(PIN);

  private LoginAndPin() {
  }

  /** A customer is logged in. */
  public static RequestPostProcessor customer(UUID customerId) {
    return login(Role.CUSTOMER, customerId, null);
  }

  /** An agent is logged in. */
  public static RequestPostProcessor agent(UUID agentId) {
    return login(Role.AGENT, null, agentId);
  }

  /** Someone who is not a customer and not an agent. */
  public static RequestPostProcessor support() {
    return login(Role.SUPPORT, null, null);
  }

  /** The admin is logged in. */
  public static RequestPostProcessor admin() {
    return login(Role.ADMIN, null, null);
  }

  private static RequestPostProcessor login(Role role, UUID customerId, UUID agentId) {
    UserPrincipal user = new UserPrincipal(UUID.randomUUID(), "test", role, customerId, agentId);
    return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
        List.of(new SimpleGrantedAuthority("ROLE_" + role))));
  }

  /** Saves the PIN in the database, without the SMS code the real way needs. */
  public static void setPin(JdbcTemplate jdbc, UUID customerId) {
    jdbc.update("update customer set pin_hash = ? where id = ?", PIN_HASH, customerId);
  }
}
