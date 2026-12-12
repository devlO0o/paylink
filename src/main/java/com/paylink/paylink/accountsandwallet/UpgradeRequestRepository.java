package com.paylink.paylink.accountsandwallet;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface UpgradeRequestRepository extends JpaRepository<UpgradeRequest, UUID> {

  boolean existsByCustomerIdAndStatus(UUID customerId, UpgradeStatus status);

  List<UpgradeRequest> findByStatusOrderByCreatedAtAsc(UpgradeStatus status);
}
