package com.paylink.paylink.billerintegration;

import java.util.Map;
import java.util.UUID;

/** Customer details used to ask a biller for the current bill amount. */
public record BillInquiryRequest(UUID serviceId, Map<String, String> inputValues) {
}
