package com.deepcommerce.apps.commerce.quote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuoteLineRepository extends JpaRepository<QuoteLine, Long> {
    List<QuoteLine> findByQuoteId(Long quoteId);
}
