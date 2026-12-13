package com.paylink.paylink.contract;

/** The answer of the fraud checks; the reason is only for a check that failed. */
public record FraudResult(boolean passed, String reason) {
}
