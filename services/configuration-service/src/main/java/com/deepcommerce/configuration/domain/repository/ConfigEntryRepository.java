package com.deepcommerce.configuration.domain.repository;

import com.deepcommerce.configuration.domain.entity.ConfigEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ConfigEntryRepository extends JpaRepository<ConfigEntry, Long> {
}
