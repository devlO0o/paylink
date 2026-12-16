package com.paylink.paylink.paymentprocessing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** One bill payment and the state it is in. */
@Entity
@Table(name = "payment")
public class Payment {

  @Id
  private UUID id;

  @Column(nullable = false, updatable = false)
  private String reference;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private PaymentChannel channel;

  @Column(nullable = false, updatable = false)
  private UUID customerId;

  @Column(nullable = false, updatable = false)
  private UUID walletId;

  @Column(updatable = false)
  private UUID agentId;

  @Column(nullable = false, updatable = false)
  private UUID serviceId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, updatable = false)
  private Map<String, String> inputValues;

  @Column(nullable = false, updatable = false, precision = 19, scale = 2)
  private BigDecimal billAmount;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal feeAmount;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal commissionAmount;

  @Column(nullable = false, precision = 19, scale = 2)
  private BigDecimal totalAmount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PaymentStatus status = PaymentStatus.INITIATED;

  private String failureReason;

  private String billerReference;

  @Column(nullable = false)
  private int retryCount;

  private Instant nextRetryAt;

  @Version
  private long version;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(nullable = false)
  private Instant updatedAt;

  private Instant completedAt;

  /** For JPA only. */
  protected Payment() {
  }

  /** Creates an initiated payment with no fee yet. The agent is null when the app is used. */
  Payment(UUID customerId, UUID walletId, UUID agentId, UUID serviceId,
      Map<String, String> inputValues, BigDecimal billAmount) {
    this.id = UUID.randomUUID();
    this.reference = "P-" + id;
    this.channel = agentId == null ? PaymentChannel.APP : PaymentChannel.AGENT;
    this.customerId = customerId;
    this.walletId = walletId;
    this.agentId = agentId;
    this.serviceId = serviceId;
    this.inputValues = inputValues;
    this.billAmount = billAmount;
    this.feeAmount = BigDecimal.ZERO;
    this.commissionAmount = BigDecimal.ZERO;
    this.totalAmount = billAmount;
    this.createdAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public String getReference() {
    return reference;
  }

  public UUID getCustomerId() {
    return customerId;
  }

  public UUID getWalletId() {
    return walletId;
  }

  public UUID getAgentId() {
    return agentId;
  }

  public UUID getServiceId() {
    return serviceId;
  }

  public Map<String, String> getInputValues() {
    return inputValues;
  }

  public BigDecimal getBillAmount() {
    return billAmount;
  }

  public BigDecimal getFeeAmount() {
    return feeAmount;
  }

  public BigDecimal getCommissionAmount() {
    return commissionAmount;
  }

  public BigDecimal getTotalAmount() {
    return totalAmount;
  }

  public String getFailureReason() {
    return failureReason;
  }

  int getRetryCount() {
    return retryCount;
  }

  public PaymentStatus getStatus() {
    return status;
  }

  /** True when both pay the same amount for the same service and account (AC-18-C). */
  boolean hasSameDataAs(Payment other) {
    return serviceId.equals(other.serviceId)
        && inputValues.equals(other.inputValues)
        && billAmount.compareTo(other.billAmount) == 0;
  }

  /** Sets the fee and the agent's commission, before the payment is saved. */
  void addFee(BigDecimal fee, BigDecimal commission) {
    feeAmount = fee;
    commissionAmount = commission;
    totalAmount = billAmount.add(fee);
  }

  /** Fraud checks passed and the wallet has enough funds. */
  public void holdFunds() {
    status = state().holdFunds().status();
  }

  /** Fraud check failed or funds are insufficient. */
  public void reject(String reason) {
    status = state().reject(reason).status();
    failureReason = reason;
  }

  /** Request sent to the biller. */
  public void sendToBiller() {
    status = state().sendToBiller().status();
  }

  /** Biller confirmed the payment. */
  public void confirm(String billerRef) {
    status = state().confirm(billerRef).status();
    billerReference = billerRef;
    completedAt = Instant.now();
  }

  /** Biller refused, or reconciliation found no payment. */
  public void refuse(String reason) {
    status = state().refuse(reason).status();
    failureReason = reason;
  }

  /** No answer from the biller within the timeout. */
  public void timeout() {
    status = state().timeout().status();
  }

  /** Plans when to ask the biller for the first time, after the payment became unknown. */
  void planFirstRetry(Instant now, List<Duration> retryAfter) {
    nextRetryAt = now.plus(retryAfter.getFirst());
  }

  /** Counts this retry and plans the next one, or none after the last. */
  void planNextRetry(List<Duration> retryAfter) {
    Instant unknownSince = nextRetryAt.minus(retryAfter.get(retryCount));
    retryCount++;
    nextRetryAt = retryCount < retryAfter.size()
        ? unknownSince.plus(retryAfter.get(retryCount)) : null;
  }

  /** Hold released back to the wallet. Only a failed payment can be refunded, never an unknown. */
  public void refund() {
    status = state().refund().status();
  }

  /** The database saves the status as text, so this gives back its state object. */
  private PaymentState state() {
    return switch (status) {
      case INITIATED -> new InitiatedState();
      case FUNDS_HELD -> new FundsHeldState();
      case SENT_TO_BILLER -> new SentToBillerState();
      case UNKNOWN -> new UnknownState();
      case COMPLETED -> new CompletedState();
      case FAILED -> new FailedState();
      case REJECTED -> new RejectedState();
      case REFUNDED -> new RefundedState();
    };
  }
}
