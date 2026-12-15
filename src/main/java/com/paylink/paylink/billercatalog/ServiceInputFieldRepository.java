package com.paylink.paylink.billercatalog;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ServiceInputFieldRepository extends JpaRepository<ServiceInputField, UUID> {

  List<ServiceInputField> findByServiceIdOrderBySortOrder(UUID serviceId);
}
