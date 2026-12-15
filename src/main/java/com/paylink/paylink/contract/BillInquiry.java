package com.paylink.paylink.contract;

import java.math.BigDecimal;

/** What a biller says a customer owes; the amount is the bill without PayLink's fee. */
public record BillInquiry(BigDecimal billAmount) {
}
