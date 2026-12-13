package com.paylink.paylink.accountsandwallet;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns refusals into ProblemDetail responses with a machine-readable "code". */
@RestControllerAdvice
class ApiErrorHandler extends ResponseEntityExceptionHandler {

  @ExceptionHandler(WalletException.class)
  ProblemDetail refused(WalletException e) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(
        HttpStatus.valueOf(e.getCode().status()), e.getMessage());
    problem.setTitle(e.getCode().name());
    problem.setProperty("code", e.getCode().name());
    return problem;
  }
}
