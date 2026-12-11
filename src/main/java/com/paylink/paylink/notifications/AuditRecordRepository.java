package com.paylink.paylink.notifications;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Read access to audit records (for tests and, later, support lookups). */
public interface AuditRecordRepository extends JpaRepository<AuditRecord, UUID> {

  /** All records about one entity (wallet, customer, agent...). */
  List<AuditRecord> findByEntityId(String entityId);
}
