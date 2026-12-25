package com.deepcommerce.apps.integration.connector;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdapterMappingVersionRepository extends JpaRepository<AdapterMappingVersion, Long> {
    List<AdapterMappingVersion> findByTenantIdAndMaisonIdOrderByProviderAscDirectionAscMappingKeyAscVersionNoDesc(
        String tenantId, String maisonId);

    List<AdapterMappingVersion> findByTenantIdAndMaisonIdAndProviderAndDirectionAndMappingKeyOrderByVersionNoDesc(
        String tenantId, String maisonId, String provider, String direction, String mappingKey);

    Optional<AdapterMappingVersion> findFirstByTenantIdAndMaisonIdAndProviderAndDirectionAndMappingKeyAndStatus(
        String tenantId, String maisonId, String provider, String direction, String mappingKey, String status);
}
