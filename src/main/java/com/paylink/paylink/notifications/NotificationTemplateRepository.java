package com.paylink.paylink.notifications;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Integer> {

  List<NotificationTemplate> findByEventType(PaymentEventType eventType);
}
