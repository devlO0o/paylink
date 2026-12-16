package com.paylink.paylink.contract;

/**
 * Which adapter talks to the biller of a service. It is active only when the service and its
 * biller are both active.
 */
public record BillerRoute(String adapterKey, boolean active) {
}
