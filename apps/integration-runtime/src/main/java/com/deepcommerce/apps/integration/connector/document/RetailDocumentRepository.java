package com.deepcommerce.apps.integration.connector.document;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RetailDocumentRepository extends JpaRepository<RetailDocument, Long> {
    Optional<RetailDocument> findByDocumentNo(String documentNo);
    List<RetailDocument> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<RetailDocument> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);
    List<RetailDocument> findByTenantIdAndCustomerIdOrderByCreatedAtDesc(String tenantId, String customerId);
}
