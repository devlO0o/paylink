package com.paylink.paylink.billerintegration;

import java.math.BigDecimal;

/** The bill amount, PayLink fee and total due to the customer. */
public record BillInquiryResponse(BigDecimal billAmount, BigDecimal fee, BigDecimal total) {
}
