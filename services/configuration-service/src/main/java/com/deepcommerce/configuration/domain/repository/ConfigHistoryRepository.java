package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ConfigHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ConfigHistoryRepository extends JpaRepository<ConfigHistory, Long> {
    Page<ConfigHistory> findByConfigKeyOrderByCreatedAtDesc(String configKey, Pageable pageable);
}
