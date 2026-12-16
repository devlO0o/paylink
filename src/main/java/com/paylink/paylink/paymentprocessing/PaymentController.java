package com.paylink.paylink.paymentprocessing;

import com.paylink.paylink.accountsandwallet.UserPrincipal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Pays a bill, reads payments and their daily totals. Errors are ProblemDetail with a code, a
 * refused payment is not an error.
 */
@RestController
class PaymentController {

  private final PaymentService service;
  private final PaymentReader reader;
  private final DailyTotalsService dailyTotals;

  PaymentController(PaymentService service, PaymentReader reader,
      DailyTotalsService dailyTotals) {
    this.service = service;
    this.reader = reader;
    this.dailyTotals = dailyTotals;
  }

  @PostMapping("/api/payments")
  ResponseEntity<PaymentResult> pay(@AuthenticationPrincipal UserPrincipal user,
      @RequestHeader("Idempotency-Key") String key, @RequestBody PayBillRequest request) {
    // only an agent may say who pays, a customer always pays from their own wallet
    UUID customerId = user.agentId() != null ? request.customerId() : user.customerId();
    requireValid(key, customerId, request);
    PaymentResult result =
        PaymentResult.of(service.pay(customerId, user.agentId(), request, key));
    HttpStatus code = switch (result.status()) {
      case COMPLETED -> HttpStatus.OK;
      case REJECTED, FAILED, REFUNDED -> HttpStatus.UNPROCESSABLE_CONTENT;
      case INITIATED, FUNDS_HELD, SENT_TO_BILLER, UNKNOWN -> HttpStatus.ACCEPTED;
    };
    return ResponseEntity.status(code).body(result);
  }

  @GetMapping("/api/payments/{id}")
  PaymentResult byId(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID id) {
    return reader.byId(user, id);
  }

  @GetMapping("/api/payments")
  PaymentDetails byReference(@AuthenticationPrincipal UserPrincipal user,
      @RequestParam String reference) {
    return reader.byReference(user, reference);
  }

  /** Only for the admin, SecurityConfig checks it for every path under /api/admin. */
  @GetMapping("/api/admin/daily-totals")
  DailyTotals dailyTotals(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
      LocalDate date) {
    return dailyTotals.of(date);
  }

  private static void requireValid(String key, UUID customerId, PayBillRequest request) {
    if (key.isBlank() || key.length() > 100) {
      throw badRequest("Idempotency-Key must have 1 to 100 characters");
    }
    if (customerId == null || request.serviceId() == null || request.inputValues() == null
        || request.pin() == null) {
      throw badRequest("customerId (for an agent), serviceId, inputValues and pin are required");
    }
    BigDecimal amount = request.amount();
    // 17 digits before the point is the most the database column can hold
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2
        || amount.precision() - amount.scale() > 17) {
      throw badRequest("amount must be positive with at most 2 decimals");
    }
  }

  private static ResponseStatusException badRequest(String reason) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
  }

  @ExceptionHandler
  ProblemDetail keyConflict(IdempotencyConflictException e) {
    return problem(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler
  ProblemDetail refusedRequest(ResponseStatusException e) {
    return problem(HttpStatus.valueOf(e.getStatusCode().value()), e.getReason());
  }

  @ExceptionHandler({MissingRequestHeaderException.class, HttpMessageNotReadableException.class})
  ProblemDetail unreadableRequest() {
    return problem(HttpStatus.BAD_REQUEST, "the Idempotency-Key header or the body is not valid");
  }

  @ExceptionHandler({MethodArgumentTypeMismatchException.class,
      MissingServletRequestParameterException.class})
  ProblemDetail badParameter() {
    return problem(HttpStatus.BAD_REQUEST, "the id, reference or date is missing or not valid");
  }

  private static ProblemDetail problem(HttpStatus status, String reason) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, reason);
    problem.setTitle(status.name());
    problem.setProperty("code", status.name());
    return problem;
  }
}
