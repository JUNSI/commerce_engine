package com.deepcommerce.apps.commerce.quote;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PriceBookRepository extends JpaRepository<PriceBook, String> {
    Optional<PriceBook> findBySkuAndActiveTrue(String sku);
}
