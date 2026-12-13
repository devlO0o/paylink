package com.paylink.paylink.messaging;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

  List<OutboxEvent> findTop100ByPublishedAtIsNullOrderByOccurredAt();
}
