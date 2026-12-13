package com.paylink.paylink.contract;

/** What the biller answered; the reason is only for a refusal. */
public record BillerResponse(BillerResult result, String billerReference, String reason) {
}
