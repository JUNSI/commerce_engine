package com.deepcommerce.apps.management.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, Long> {
    List<NotificationTemplate> findByTenantIdAndMaisonIdOrderByTemplateCodeAscChannelAscLocaleAscVersionNoDesc(
        String tenantId, String maisonId);

    List<NotificationTemplate> findByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleOrderByVersionNoDesc(
        String tenantId, String maisonId, String templateCode, String channel, String locale);

    Optional<NotificationTemplate> findFirstByTenantIdAndMaisonIdAndTemplateCodeAndChannelAndLocaleAndStatus(
        String tenantId, String maisonId, String templateCode, String channel, String locale, String status);
}
