package com.deepcommerce.detection.domain.repository;

import com.deepcommerce.detection.domain.entity.WhitelistEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface WhitelistEntryRepository extends JpaRepository<WhitelistEntry, Long> {
    List<WhitelistEntry> findByTypeAndValue(String type, String value);
    List<WhitelistEntry> findByType(String type);
}
