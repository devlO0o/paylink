package com.paylink.paylink.accountsandwallet;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Login, logout (handled by Spring Security), current user and CSRF token. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

  private static final int IDLE_SECONDS = 30 * 60;

  private final AccountService accounts;
  private final SecurityContextRepository contexts;

  AuthController(AccountService accounts, SecurityContextRepository contexts) {
    this.accounts = accounts;
    this.contexts = contexts;
  }

  record LoginRequest(String login, String password) {
  }

  record Me(UUID userId, String login, Role role) {
  }

  /** Call first: sets the XSRF-TOKEN cookie that every POST, PUT and DELETE must echo. */
  @GetMapping("/csrf")
  Map<String, String> csrf(CsrfToken token) {
    return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
  }

  @PostMapping("/login")
  Me login(@RequestBody LoginRequest body, HttpServletRequest request,
      HttpServletResponse response) {
    UserPrincipal user = accounts.authenticate(body.login(), body.password());
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
        List.of(new SimpleGrantedAuthority("ROLE_" + user.role()))));
    SecurityContextHolder.setContext(context);
    request.getSession(true);
    request.changeSessionId(); // new session id after login (session fixation)
    request.getSession().setMaxInactiveInterval(IDLE_SECONDS);
    contexts.saveContext(context, request, response);
    return new Me(user.id(), user.login(), user.role());
  }

  @GetMapping("/me")
  Me me(@AuthenticationPrincipal UserPrincipal user) {
    return new Me(user.id(), user.login(), user.role());
  }
}
