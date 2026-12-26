package com.deepcommerce.apps.commerce.quote;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuoteRepository extends JpaRepository<Quote, Long> {
    Optional<Quote> findByQuoteNo(String quoteNo);
    Optional<Quote> findByTenantIdAndQuoteNo(String tenantId, String quoteNo);
    List<Quote> findByTenantIdOrderByCreatedAtDesc(String tenantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM Quote q WHERE q.tenantId = :tenantId AND q.quoteNo = :quoteNo")
    Optional<Quote> findByTenantIdAndQuoteNoForUpdate(@Param("tenantId") String tenantId,
                                                      @Param("quoteNo") String quoteNo);
}
