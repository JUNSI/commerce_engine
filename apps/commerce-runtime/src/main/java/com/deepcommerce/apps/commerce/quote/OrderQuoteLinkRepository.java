package com.deepcommerce.apps.commerce.quote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrderQuoteLinkRepository extends JpaRepository<OrderQuoteLink, Long> {
    Optional<OrderQuoteLink> findByTenantIdAndQuoteNo(String tenantId, String quoteNo);
    Optional<OrderQuoteLink> findByTenantIdAndOrderNo(String tenantId, String orderNo);
}
