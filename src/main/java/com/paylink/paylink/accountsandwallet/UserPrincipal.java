package com.paylink.paylink.accountsandwallet;

import java.io.Serializable;
import java.util.UUID;

/**
 * The logged-in user, kept in the HTTP session. Controllers in any module get it with
 * {@code @AuthenticationPrincipal UserPrincipal user}; customerId is null unless a
 * customer, agentId is null unless an agent.
 */
public record UserPrincipal(UUID id, String login, Role role, UUID customerId, UUID agentId)
    implements Serializable {
}
