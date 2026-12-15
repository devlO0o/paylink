package com.paylink.paylink.billercatalog;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface BillerServiceRepository extends JpaRepository<BillerService, UUID> {

  List<BillerService> findByBillerIdOrderByName(UUID billerId);

  boolean existsByBillerIdAndCode(UUID billerId, String code);
}
