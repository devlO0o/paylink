package com.paylink.paylink.contract;

import java.util.Optional;
import java.util.UUID;

/** Tells the biller integration which biller a service belongs to. */
public interface BillerLookup {

  /** Empty means that there is no such service. */
  Optional<BillerRoute> find(UUID serviceId);
}
