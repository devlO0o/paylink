
package com.paylink.paylink.accountsandwallet;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Session login with roles (FR-02, NFR-06). Everything needs a login unless listed as public;
 * CSRF stays on: clients read the XSRF-TOKEN cookie and send it in the X-XSRF-TOKEN header.
 */
@Configuration
class SecurityConfig {

  @Bean
  SecurityFilterChain api(HttpSecurity http) throws Exception {
    http
        .csrf(csrf -> csrf
            .ignoringRequestMatchers(request ->
                "POST".equals(request.getMethod())
                    && "/api/callbacks/topupnet".equals(request.getServletPath()))
            .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
            .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
        .authorizeHttpRequests(auth -> auth
            .requestMatchers(HttpMethod.POST, "/api/callbacks/topupnet").permitAll()
            .requestMatchers("/actuator/health", "/api/auth/csrf", "/api/auth/login",
                "/api/customers/register", "/api/customers/register/otp").permitAll()
            // the API page itself: the login is on it, and every call still checks its own rule
            .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
            .requestMatchers("/api/admin/**").hasRole("ADMIN")
            .requestMatchers("/api/restrictions/**").hasAnyRole("ADMIN", "SUPPORT")
            .requestMatchers("/api/customers/me/**", "/api/wallets/**").hasRole("CUSTOMER")
            .requestMatchers("/api/agent/**").hasRole("AGENT")
            .requestMatchers("/api/payments/*/notifications").hasAnyRole("ADMIN", "SUPPORT")
            .requestMatchers("/api/fees/**").hasAnyRole("CUSTOMER", "AGENT")
            .anyRequest().authenticated())
        .exceptionHandling(errors -> errors
            .authenticationEntryPoint((request, response, e) ->
                problem(response, 401, "UNAUTHENTICATED", "login required"))
            .accessDeniedHandler((request, response, e) -> {
              if (e instanceof CsrfException) {
                problem(response, 403, "CSRF_INVALID", "missing or wrong CSRF token");
              } else {
                problem(response, 403, "FORBIDDEN", "your role cannot do this");
              }
            }))
        .formLogin(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .logout(logout -> logout
            .logoutUrl("/api/auth/logout")
            .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)));
    return http.build();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  SecurityContextRepository securityContextRepository() {
    return new HttpSessionSecurityContextRepository();
  }

  private static void problem(HttpServletResponse response, int status, String code,
      String detail) throws IOException {
    response.setStatus(status);
    response.setContentType("application/problem+json");
    response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + code
        + "\",\"status\":" + status + ",\"detail\":\"" + detail + "\",\"code\":\"" + code + "\"}");
  }
}
