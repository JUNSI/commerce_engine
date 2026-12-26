package com.deepcommerce.apps.management.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {
    Optional<NotificationPreference> findByTenantIdIsNullAndChannelAndRecipient(String channel, String recipient);
    Optional<NotificationPreference> findByTenantIdAndChannelAndRecipient(String tenantId, String channel, String recipient);
    List<NotificationPreference> findByTenantIdOrderByChannelAscRecipientAsc(String tenantId);
}
