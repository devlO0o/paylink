package com.paylink.paylink.contract;

import java.util.UUID;

/** What the fees need to know about a service: its category, and its biller for promotions. */
public record ServiceInfo(BillerCategory category, UUID billerId) {
}
