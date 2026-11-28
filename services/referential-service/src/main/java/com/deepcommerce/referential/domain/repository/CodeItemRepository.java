package com.deepcommerce.referential.domain.repository;

import com.deepcommerce.referential.domain.entity.CodeItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CodeItemRepository extends JpaRepository<CodeItem, Long> {

    List<CodeItem> findByTableCodeAndLocaleAndActiveTrueOrderBySortOrder(String tableCode, String locale);

    List<CodeItem> findByTableCodeAndItemCodeAndLocale(String tableCode, String itemCode, String locale);
}
