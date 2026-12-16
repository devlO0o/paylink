package com.paylink.paylink.paymentprocessing;

/** One try of something that can be tried again. The scheduler runs it without knowing what. */
interface RetryableCommand {

  /** Does the try. True means finished, so no other try is needed. */
  boolean execute();

  /** The number of this try, the first one is 1. */
  int attempt();

  /** Called when the last try did not finish it. */
  void onExhausted();
}
