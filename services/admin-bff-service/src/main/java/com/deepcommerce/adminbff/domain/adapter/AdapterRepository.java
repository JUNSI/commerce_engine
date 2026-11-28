package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdapterRepository extends JpaRepository<Adapter, Long> {
    Optional<Adapter> findByVendor(String vendor);
    List<Adapter> findByType(String type);
    List<Adapter> findByActiveTrue();
}
