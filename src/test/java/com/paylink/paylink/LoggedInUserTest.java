package com.paylink.paylink;

import static org.assertj.core.api.Assertions.assertThat;

import com.paylink.paylink.accountsandwallet.Actors;
import com.paylink.paylink.accountsandwallet.Role;
import com.paylink.paylink.accountsandwallet.UserPrincipal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Lives outside the accounts package on purpose: other modules must be able to do this. */
class LoggedInUserTest {

  @AfterEach
  void logOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void otherModulesCanReadTheUserAndTheAuditActor() {
    assertThat(Actors.current()).isEqualTo("SYSTEM");

    UserPrincipal user = new UserPrincipal(UUID.randomUUID(), "01000000000", Role.CUSTOMER,
        UUID.randomUUID(), null);
    SecurityContextHolder.getContext().setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(user, null, List.of()));

    assertThat(Actors.current()).isEqualTo("USER:" + user.id());
  }
}
