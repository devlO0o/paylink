package com.paylink.paylink.fraudchecks;

/** The check that refused a payment, and the reason the customer sees. */
record Refusal(String rule, String reason) {
}
