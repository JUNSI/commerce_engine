package com.deepcommerce.apps.commerce.ownership;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ScopedCommandReceiptRepository extends JpaRepository<ScopedCommandReceipts, Long> {
    Optional<ScopedCommandReceipts> findByTenantIdAndCommandIdAndCommandType(String tenantId, String commandId, String commandType);
}
