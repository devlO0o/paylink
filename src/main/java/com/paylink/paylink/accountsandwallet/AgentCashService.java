package com.paylink.paylink.accountsandwallet;

import com.paylink.paylink.notifications.AuditLog;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Agents turn received cash into wallet money, inside an allowance an admin gives (FR-06). */
@Service
class AgentCashService {

  private static final String AGENT = "AGENT";

  private final AgentRepository agents;
  private final CustomerRepository customers;
  private final CashDepositRepository deposits;
  private final WalletService wallets;
  private final AuditLog audit;

  AgentCashService(AgentRepository agents, CustomerRepository customers,
      CashDepositRepository deposits, WalletService wallets, AuditLog audit) {
    this.agents = agents;
    this.customers = customers;
    this.deposits = deposits;
    this.wallets = wallets;
    this.audit = audit;
  }

  // ---------------------------------------------------------------- the agent's deposits

  @Transactional(readOnly = true)
  Agent agent(UUID agentId) {
    return agents.findById(agentId).orElseThrow(AgentCashService::agentNotFound);
  }

  /** Saves a pending deposit. The checks run here too, so the agent knows before taking cash. */
  @Transactional
  CashDeposit submit(UUID agentId, String phone, BigDecimal amount) {
    requireAmount(amount);
    Customer customer = phone == null ? null : customers.findByPhone(phone).orElse(null);
    if (customer == null) {
      throw new WalletException(ErrorCode.CUSTOMER_NOT_FOUND, "no customer with that phone");
    }
    UUID walletId = wallets.customerWallet(customer.getId());
    requireAllowed(agent(agentId), walletId, amount);
    return deposits.save(new CashDeposit(agentId, walletId, amount));
  }

  /**
   * The agent confirms that the cash was received: uses the allowance and credits the wallet in one
   * transaction. A repeated call changes nothing. A refusal is audited, so it must not roll back.
   */
  @Transactional(noRollbackFor = WalletException.class)
  CashDeposit confirm(UUID agentId, String reference) {
    CashDeposit deposit = deposits.lockOwn(reference, agentId).orElse(null);
    if (deposit != null && deposit.getStatus() == DepositStatus.SUCCESSFUL) {
      return deposit;
    }
    Agent agent = lockAgent(agentId);
    try {
      if (deposit == null) {
        throw depositNotFound();
      }
      if (deposit.getStatus() != DepositStatus.PENDING) {
        throw new WalletException(ErrorCode.DEPOSIT_ALREADY_CLOSED, "deposit was cancelled");
      }
      requireAllowed(agent, deposit.getWalletId(), deposit.getAmount());
    } catch (WalletException e) {
      audit.record(Actors.current(), "REFUSE_DEPOSIT", AGENT, agentId.toString(),
          (deposit == null ? "" : reference + ": ") + e.getCode(),
          deposit == null ? null : deposit.getAmount(), "REFUSED");
      throw e;
    }
    agent.setAllowance(agent.getAllowance().subtract(deposit.getAmount()));
    wallets.topUp(deposit.getWalletId(), deposit.getAmount(),
        TopUpSource.AGENT_CASH + " " + reference + " by agent " + agentId);
    deposit.close(DepositStatus.SUCCESSFUL);
    return deposit;
  }

  /** The cash was not taken after all. Allowed for a suspended agent too. */
  @Transactional
  CashDeposit cancel(UUID agentId, String reference) {
    CashDeposit deposit = deposits.lockOwn(reference, agentId)
        .orElseThrow(AgentCashService::depositNotFound);
    if (deposit.getStatus() == DepositStatus.SUCCESSFUL) {
      throw new WalletException(ErrorCode.DEPOSIT_ALREADY_CLOSED, "deposit was confirmed");
    }
    if (deposit.getStatus() == DepositStatus.PENDING) {
      deposit.close(DepositStatus.FAILED);
    }
    return deposit;
  }

  // ---------------------------------------------------------------- the admin's side (UC-21)

  @Transactional(readOnly = true)
  List<Agent> agents() {
    return agents.findAll(Sort.by("shopName", "terminalId"));
  }

  @Transactional
  Agent addAllowance(UUID agentId, BigDecimal amount) {
    requireAmount(amount);
    Agent agent = lockAgent(agentId);
    BigDecimal total = agent.getAllowance().add(amount);
    requireAmount(total); // together they must still fit the column
    agent.setAllowance(total);
    audit.record(Actors.current(), "ADD_ALLOWANCE", AGENT, agentId.toString(), "now " + total,
        amount, "SUCCESS");
    return agent;
  }

  @Transactional
  Agent setActive(UUID agentId, boolean active) {
    Agent agent = lockAgent(agentId);
    if (agent.isActive() != active) {
      agent.setActive(active);
      audit.record(Actors.current(), active ? "ACTIVATE_AGENT" : "SUSPEND_AGENT", AGENT,
          agentId.toString(), null, null, "SUCCESS");
    }
    return agent;
  }

  // ---------------------------------------------------------------- checks

  private void requireAllowed(Agent agent, UUID walletId, BigDecimal amount) {
    if (!agent.isActive()) {
      throw new WalletException(ErrorCode.AGENT_SUSPENDED, "this agent is suspended");
    }
    if (wallets.isRestricted(walletId)) {
      throw new WalletException(ErrorCode.WALLET_RESTRICTED, "wallet is restricted");
    }
    if (agent.getAllowance().compareTo(amount) < 0) {
      throw new WalletException(ErrorCode.ALLOWANCE_EXCEEDED,
          "deposit is above the allowance of " + agent.getAllowance() + " EGP");
    }
  }

  private static void requireAmount(BigDecimal amount) {
    if (!Money.isValid(amount) || amount.signum() == 0) {
      throw new WalletException(ErrorCode.INVALID_AMOUNT,
          "amount must be positive with at most 2 decimals");
    }
  }

  private Agent lockAgent(UUID agentId) {
    return agents.lockById(agentId).orElseThrow(AgentCashService::agentNotFound);
  }

  private static WalletException agentNotFound() {
    return new WalletException(ErrorCode.AGENT_NOT_FOUND, "agent not found");
  }

  private static WalletException depositNotFound() {
    return new WalletException(ErrorCode.DEPOSIT_NOT_FOUND, "you have no such deposit");
  }
}
