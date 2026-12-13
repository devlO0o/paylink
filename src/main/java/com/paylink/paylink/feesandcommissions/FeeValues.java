package com.paylink.paylink.feesandcommissions;

import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** The numbers of a fee rule. Only those of its type are set, the others are null. */
@Embeddable
record FeeValues(BigDecimal fixedFee, BigDecimal percent, BigDecimal minFee, BigDecimal threshold,
    BigDecimal lowFee, BigDecimal highFee) {
}
