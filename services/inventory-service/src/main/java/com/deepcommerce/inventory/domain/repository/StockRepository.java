package com.deepcommerce.inventory.domain.repository;

import com.deepcommerce.inventory.domain.entity.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface StockRepository extends JpaRepository<Stock, Long> {
    Optional<Stock> findBySkuId(String sku);
}
