package com.paylink.paylink.contract;

import java.math.BigDecimal;
import java.util.UUID;

/** Calculates fees. Results have at most 2 decimals, because the wallet refuses more. */
public interface FeeCalculator {

  /** The fee the customer pays on top of the bill. */
  BigDecimal calculate(UUID serviceId, BigDecimal billAmount);

  /** The agent's 40% of the fee. */
  BigDecimal commission(BigDecimal fee);
}
