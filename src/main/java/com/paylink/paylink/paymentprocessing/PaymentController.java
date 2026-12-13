package com.paylink.paylink.paymentprocessing;

import java.math.BigDecimal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The pay endpoint. Every answer has a status and a reason in its body. */
@RestController
class PaymentController {

  private final PaymentService service;

  PaymentController(PaymentService service) {
    this.service = service;
  }

  @PostMapping("/api/payments")
  ResponseEntity<PaymentResult> pay(@RequestHeader("Idempotency-Key") String key,
      @RequestBody PayBillRequest request) {
    requireValid(key, request);
    PaymentResult result = PaymentResult.of(service.pay(request, key));
    HttpStatus code = switch (result.status()) {
      case COMPLETED -> HttpStatus.OK;
      case REJECTED, FAILED, REFUNDED -> HttpStatus.UNPROCESSABLE_CONTENT;
      case INITIATED, FUNDS_HELD, SENT_TO_BILLER, UNKNOWN -> HttpStatus.ACCEPTED;
    };
    return ResponseEntity.status(code).body(result);
  }

  private static void requireValid(String key, PayBillRequest request) {
    if (key.isBlank() || key.length() > 100) {
      throw badRequest("Idempotency-Key must have 1 to 100 characters");
    }
    if (request.customerId() == null || request.serviceId() == null
        || request.inputValues() == null) {
      throw badRequest("customerId, serviceId and inputValues are required");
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
  ResponseEntity<Map<String, String>> keyConflict(IdempotencyConflictException e) {
    return error(HttpStatus.CONFLICT, e.getMessage());
  }

  @ExceptionHandler
  ResponseEntity<Map<String, String>> refusedRequest(ResponseStatusException e) {
    return error(HttpStatus.valueOf(e.getStatusCode().value()), e.getReason());
  }

  @ExceptionHandler({MissingRequestHeaderException.class, HttpMessageNotReadableException.class})
  ResponseEntity<Map<String, String>> unreadableRequest() {
    return error(HttpStatus.BAD_REQUEST, "the Idempotency-Key header or the body is not valid");
  }

  private static ResponseEntity<Map<String, String>> error(HttpStatus code, String reason) {
    return ResponseEntity.status(code).body(Map.of("status", code.name(), "reason", reason));
  }
}
