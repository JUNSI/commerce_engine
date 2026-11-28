package com.deepcommerce.compliance.domain.repository;

import com.deepcommerce.compliance.domain.entity.BlacklistEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface BlacklistEntryRepository extends JpaRepository<BlacklistEntry, Long> {
    List<BlacklistEntry> findByTypeAndValue(String type, String value);
    List<BlacklistEntry> findByType(String type);
    List<BlacklistEntry> findByExpiryAtAfter(LocalDateTime now);
}
