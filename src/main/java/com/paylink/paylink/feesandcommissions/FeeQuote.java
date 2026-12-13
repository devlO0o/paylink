package com.paylink.paylink.feesandcommissions;

import java.math.BigDecimal;

/** What the customer sees before paying: bill, fee and total (AC-13-D). */
record FeeQuote(BigDecimal amount, BigDecimal fee, BigDecimal total) {
}
