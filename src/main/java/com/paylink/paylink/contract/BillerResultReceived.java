package com.paylink.paylink.contract;

/**
 * A biller sent its final answer later, for example TopUpNet's callback. The payment core
 * decides the new state of the payment; the biller integration never changes a payment itself.
 */
public record BillerResultReceived(String reference, BillerResponse response) {
}
