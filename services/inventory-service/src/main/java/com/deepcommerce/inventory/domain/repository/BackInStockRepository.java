package com.deepcommerce.inventory.domain.repository;

import com.deepcommerce.inventory.domain.entity.BackInStockRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BackInStockRepository extends JpaRepository<BackInStockRegistration, Long> {
    List<BackInStockRegistration> findBySkuAndStatus(String sku, String status);
    List<BackInStockRegistration> findByCustomerExternalId(String customerExternalId);
}
