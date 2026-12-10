package com.paylink.paylink.accountsandwallet;

/** A refused wallet operation; {@link #getCode()} says why (e.g. INSUFFICIENT_FUNDS). */
public class WalletException extends RuntimeException {

  private final ErrorCode code;

  /** Creates the exception with its reason code and a readable message. */
  public WalletException(ErrorCode code, String message) {
    super(message);
    this.code = code;
  }

  public ErrorCode getCode() {
    return code;
  }
}
