package com.paylink.paylink.billerintegration;

import com.paylink.paylink.accountsandwallet.ErrorCode;
import com.paylink.paylink.accountsandwallet.WalletException;
import com.paylink.paylink.contract.BillInquiry;
import com.paylink.paylink.contract.BillerGateway;
import com.paylink.paylink.contract.BillerLookup;
import com.paylink.paylink.contract.BillerResponse;
import com.paylink.paylink.contract.BillerResult;
import com.paylink.paylink.contract.BillerRoute;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

/**
 * Sends each call to the adapter of the biller that owns the service, and waits at most the
 * configured time. Whatever is not clear for a payment is TIMEOUT and never REFUSED.
 * There is no database transaction around a call to a biller.
 */
@Service
@EnableConfigurationProperties(BillerSettings.class)
class RoutingBillerGateway implements BillerGateway {

  private static final Logger log = LoggerFactory.getLogger(RoutingBillerGateway.class);
  private static final BillerResponse NOT_SURE =
      new BillerResponse(BillerResult.TIMEOUT, null, null);

  private final BillerLookup lookup;
  private final BillerAdapterFactory adapters;
  private final Duration timeout;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  RoutingBillerGateway(BillerLookup lookup, BillerAdapterFactory adapters,
      BillerSettings settings) {
    this.lookup = lookup;
    this.adapters = adapters;
    this.timeout = settings.timeout();
  }

  @Override
  public BillerResponse pay(UUID serviceId, String reference, Map<String, String> inputValues,
      BigDecimal amount) {
    Resolved resolved = resolve(serviceId, true);
    if (resolved.adapter() == null) {
      return new BillerResponse(BillerResult.REFUSED, null, resolved.refusal());
    }
    return withDeadline(reference, () -> resolved.adapter().pay(reference, inputValues, amount));
  }

  @Override
  public Optional<BillInquiry> inquire(UUID serviceId, Map<String, String> inputValues) {
    Resolved resolved = resolve(serviceId, true);
    if (resolved.adapter() == null) {
      throw new WalletException(resolved.errorCode(), resolved.refusal());
    }
    if (!resolved.supportsInquiry()) {
      throw new WalletException(
          ErrorCode.INVALID_SERVICE, "this service does not support bill inquiry");
    }
    return withInquiryDeadline(() -> resolved.adapter().inquire(inputValues));
  }

  @Override
  public BillerResponse query(UUID serviceId, String reference) {
    Resolved resolved = resolve(serviceId, false);
    if (resolved.adapter() == null) {
      return NOT_SURE;
    }
    return withDeadline(reference, () -> resolved.adapter().query(reference));
  }

  private Resolved resolve(UUID serviceId, boolean mustBeActive) {
    Optional<BillerRoute> route = lookup.find(serviceId);
    if (route.isEmpty()) {
      return Resolved.refused(
          ErrorCode.SERVICE_NOT_FOUND, "this service does not exist");
    }
    if (mustBeActive && !route.get().active()) {
      return Resolved.refused(
          ErrorCode.SERVICE_NOT_FOUND, "this service is not available now");
    }
    return adapters.find(route.get().adapterKey())
        .map(adapter -> Resolved.of(adapter, route.get().supportsInquiry()))
        .orElseGet(() -> Resolved.refused(
            ErrorCode.BILLER_UNAVAILABLE, "this biller is not connected"));
  }

  private BillerResponse withDeadline(String reference, Callable<BillerResponse> call) {
    Future<BillerResponse> future = executor.submit(call);
    try {
      return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      log.warn("No answer from the biller for {} in {}", reference, timeout);
      return NOT_SURE;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return NOT_SURE;
    } catch (ExecutionException e) {
      log.error("Error while asking the biller about {}", reference, e.getCause());
      return NOT_SURE;
    }
  }

  private Optional<BillInquiry> withInquiryDeadline(
      Callable<Optional<BillInquiry>> call) {
    Future<Optional<BillInquiry>> future = executor.submit(call);
    try {
      return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      log.warn("Biller inquiry did not answer in {}", timeout);
      throw new WalletException(
          ErrorCode.BILLER_UNAVAILABLE, "the biller did not answer in time");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new WalletException(
          ErrorCode.BILLER_UNAVAILABLE, "the biller inquiry was interrupted");
    } catch (ExecutionException e) {
      if (e.getCause() instanceof WalletException walletException) {
        throw walletException;
      }
      log.error("Error while asking the biller for an inquiry", e.getCause());
      throw new WalletException(
          ErrorCode.BILLER_UNAVAILABLE, "the biller cannot answer now");
    }
  }

  /** An adapter to call, or the reason and code why there is none. */
  private record Resolved(
      BillerAdapter adapter, String refusal, boolean supportsInquiry, ErrorCode errorCode) {

    static Resolved of(BillerAdapter adapter, boolean supportsInquiry) {
      return new Resolved(adapter, null, supportsInquiry, null);
    }

    static Resolved refused(ErrorCode errorCode, String reason) {
      return new Resolved(null, reason, false, errorCode);
    }
  }
}
