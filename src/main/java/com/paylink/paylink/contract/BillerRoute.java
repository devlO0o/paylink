package com.paylink.paylink.contract;

/**
 * Which adapter talks to the biller of a service, and whether inquiry is supported.
 * It is active only when the service and its biller are both active.
 */
public record BillerRoute(String adapterKey, boolean active, boolean supportsInquiry) {

  /** Keeps existing callers compatible while new catalog code supplies the capability. */
  public BillerRoute(String adapterKey, boolean active) {
    this(adapterKey, active, true);
  }
}
