package com.paylink.paylink.accountsandwallet;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** A customer's own wallet: balance (FR-03), history (FR-08), top-up. Owner only (NFR-06). */
@RestController
@RequestMapping("/api/wallets/{walletId}")
class WalletController {

  private static final int MAX_PAGE_SIZE = 100;

  private final AccountService accounts;
  private final WalletService wallets;

  WalletController(AccountService accounts, WalletService wallets) {
    this.accounts = accounts;
    this.wallets = wallets;
  }

  record Balance(UUID walletId, BigDecimal available, BigDecimal held, BigDecimal total) {
  }

  record Entry(EntryType type, BigDecimal amount, UUID paymentId, String reason,
      Instant createdAt) {
  }

  record History(List<Entry> items, int page, int size, long totalElements, int totalPages) {
  }

  record TopUpRequest(BigDecimal amount, String source) {
  }

  @GetMapping("/balance")
  Balance balance(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID walletId) {
    return balanceOf(accounts.ownedWallet(user, walletId));
  }

  @GetMapping("/history")
  History history(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID walletId,
      @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
    accounts.ownedWallet(user, walletId);
    if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
      throw new WalletException(ErrorCode.INVALID_PAGE, "page >= 0 and size between 1 and 100");
    }
    Page<LedgerEntry> result = wallets.history(walletId, page, size);
    List<Entry> items = result.getContent().stream().map(e -> new Entry(e.getType(),
        e.getAmount(), e.getPaymentId(), e.getReason(), e.getCreatedAt())).toList();
    return new History(items, page, size, result.getTotalElements(), result.getTotalPages());
  }

  @PostMapping("/top-ups")
  @ResponseStatus(HttpStatus.CREATED)
  Balance topUp(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID walletId,
      @RequestBody TopUpRequest body) {
    accounts.ownedWallet(user, walletId);
    // AGENT_CASH only comes from an agent, see AgentCashService
    if (!"CARD".equals(body.source()) && !"BANK_TRANSFER".equals(body.source())) {
      throw new WalletException(ErrorCode.INVALID_TOP_UP_SOURCE,
          "source must be CARD or BANK_TRANSFER");
    }
    wallets.topUp(walletId, body.amount(), TopUpSource.valueOf(body.source()));
    return balanceOf(wallets.getWallet(walletId));
  }

  private static Balance balanceOf(Wallet wallet) {
    return new Balance(wallet.getId(), wallet.getAvailableBalance(), wallet.getHeldBalance(),
        wallet.getAvailableBalance().add(wallet.getHeldBalance()));
  }
}
