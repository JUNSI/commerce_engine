package com.deepcommerce.referential.domain.repository;

import com.deepcommerce.referential.domain.entity.CodeTable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CodeTableRepository extends JpaRepository<CodeTable, Long> {
    Optional<CodeTable> findByTableCode(String tableCode);
}
