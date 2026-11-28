package com.deepcommerce.adminbff.domain.config;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReferentialRepository extends JpaRepository<Referential, Long> {
    List<Referential> findByCategory(String category);
}
