package com.paylink.paylink.billerintegration;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Picks the adapter of a biller by the key of the catalog. */
@Component
class BillerAdapterFactory {

  private final Map<String, BillerAdapter> byKey;

  BillerAdapterFactory(List<BillerAdapter> adapters) {
    this.byKey = adapters.stream()
        .collect(Collectors.toMap(BillerAdapter::key, Function.identity()));
  }

  Optional<BillerAdapter> find(String key) {
    return Optional.ofNullable(byKey.get(key));
  }
}
