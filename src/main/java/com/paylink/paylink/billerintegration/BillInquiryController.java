package com.paylink.paylink.billerintegration;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.FeeCalculator;
import com.paylink.paylink.contract.PaymentInputValidator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Lets a customer check a bill and its PayLink fee before paying it. */
@RestController
class BillInquiryController {

  private final PaymentInputValidator validator;
  private final BillerGateway billers;
  private final FeeCalculator fees;

  BillInquiryController(
      PaymentInputValidator validator, BillerGateway billers, FeeCalculator fees) {
    this.validator = validator;
    this.billers = billers;
    this.fees = fees;
  }

  @PostMapping("/api/bills/inquiry")
  BillInquiryResponse inquire(@RequestBody BillInquiryRequest request) {
    if (request == null || request.serviceId() == null) {
      throw new WalletException(ErrorCode.INVALID_INPUT, "serviceId is required");
    }

    validator.validateInputs(request.serviceId(), request.inputValues());
    BillInquiry inquiry = billers.inquire(request.serviceId(), request.inputValues())
        .orElseThrow(() -> new WalletException(
            ErrorCode.BILL_NOT_FOUND, "the biller has no bill for these details"));

    validator.validate(request.serviceId(), request.inputValues(), inquiry.billAmount());

    BigDecimal billAmount = inquiry.billAmount().setScale(2, RoundingMode.HALF_UP);
    BigDecimal fee = fees.calculate(request.serviceId(), billAmount)
        .setScale(2, RoundingMode.HALF_UP);
    BigDecimal total = billAmount.add(fee).setScale(2, RoundingMode.HALF_UP);
    return new BillInquiryResponse(billAmount, fee, total);
  }
}
