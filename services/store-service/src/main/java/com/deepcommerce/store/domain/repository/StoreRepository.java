package com.deepcommerce.store.domain.repository;

import com.deepcommerce.store.domain.entity.Store;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface StoreRepository extends JpaRepository<Store, Long> {
    Optional<Store> findByBoutiqueCode(String boutiqueCode);
    List<Store> findByCountryAndActiveTrue(String country);
    List<Store> findByStatus(String status);
}
