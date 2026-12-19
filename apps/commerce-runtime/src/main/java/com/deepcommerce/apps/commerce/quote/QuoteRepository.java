package com.deepcommerce.apps.commerce.quote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuoteRepository extends JpaRepository<Quote, Long> {
    Optional<Quote> findByQuoteNo(String quoteNo);
    Optional<Quote> findByTenantIdAndQuoteNo(String tenantId, String quoteNo);
    List<Quote> findByTenantIdOrderByCreatedAtDesc(String tenantId);
}
