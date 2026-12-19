package com.deepcommerce.adapterframework.callback;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface IntegrationCallbackRepository extends JpaRepository<IntegrationCallback, Long> {

    boolean existsByTenantIdAndVendorAndBizKeyAndPayloadHash(
            String tenantId, String vendor, String bizKey, String payloadHash);
}
