package com.paylink.paylink.fraudchecks;

import java.math.BigDecimal;
import java.util.UUID;

/** The payment that goes through the chain. It is already saved as Initiated. */
record PaymentToCheck(UUID customerId, UUID walletId, BigDecimal billAmount) {
}
