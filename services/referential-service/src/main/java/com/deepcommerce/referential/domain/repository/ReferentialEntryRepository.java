package com.deepcommerce.referential.domain.repository;

import com.deepcommerce.referential.domain.entity.ReferentialEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReferentialEntryRepository extends JpaRepository<ReferentialEntry, Long> {
    List<ReferentialEntry> findByCategoryAndActiveTrue(String category);
}
