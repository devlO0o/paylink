package com.paylink.paylink.accountsandwallet;

import java.io.Serializable;
import java.util.UUID;

/** The logged-in user, kept in the HTTP session. */
record UserPrincipal(UUID id, String login, Role role, UUID customerId) implements Serializable {
}
