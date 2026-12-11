package com.paylink.paylink.paymentprocessing;

/** A saved payment, and whether it is new or an old one with the same idempotency key. */
record SavedPayment(Payment payment, boolean isNew) {
}
