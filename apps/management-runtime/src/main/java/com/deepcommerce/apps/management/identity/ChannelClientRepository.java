package com.deepcommerce.apps.management.identity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ChannelClientRepository extends JpaRepository<ChannelClient, Long> {
    Optional<ChannelClient> findByClientId(String clientId);
    List<ChannelClient> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<ChannelClient> findByTenantIdAndPartnerId(String tenantId, String partnerId);
}
