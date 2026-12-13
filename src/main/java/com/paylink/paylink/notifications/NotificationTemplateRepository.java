package com.paylink.paylink.notifications;

import com.paylink.paylink.contract.PaymentEventType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Integer> {

  List<NotificationTemplate> findByEventType(PaymentEventType eventType);
}
