package com.deepcommerce.apps.commerce.rma;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReturnCaseRepository extends JpaRepository<ReturnCase, Long> {
    Optional<ReturnCase> findByTenantIdAndReturnNo(String tenantId, String returnNo);
    Optional<ReturnCase> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    List<ReturnCase> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);

    @Query(value = "SELECT r FROM ReturnCase r WHERE r.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR r.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR r.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR r.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR r.status = :status) "
        + "AND (:orderNo IS NULL OR r.orderNo = :orderNo) "
        + "AND (:search IS NULL OR LOWER(r.returnNo) LIKE :search "
        + "OR LOWER(r.orderNo) LIKE :search OR LOWER(COALESCE(r.reason, '')) LIKE :search) "
        + "ORDER BY r.createdAt DESC, r.id DESC",
        countQuery = "SELECT COUNT(r) FROM ReturnCase r WHERE r.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR r.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR r.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR r.sellingEntityId = :sellingEntityId) "
        + "AND (:status IS NULL OR r.status = :status) "
        + "AND (:orderNo IS NULL OR r.orderNo = :orderNo) "
        + "AND (:search IS NULL OR LOWER(r.returnNo) LIKE :search "
        + "OR LOWER(r.orderNo) LIKE :search OR LOWER(COALESCE(r.reason, '')) LIKE :search)")
    Page<ReturnCase> searchScoped(@Param("tenantId") String tenantId,
                                  @Param("maisonId") String maisonId,
                                  @Param("marketId") String marketId,
                                  @Param("sellingEntityId") String sellingEntityId,
                                  @Param("status") String status,
                                  @Param("orderNo") String orderNo,
                                  @Param("search") String search,
                                  Pageable pageable);

    @Query("SELECT r.status, COUNT(r) FROM ReturnCase r WHERE r.tenantId = :tenantId "
        + "AND (:maisonId IS NULL OR r.maisonId = :maisonId) "
        + "AND (:marketId IS NULL OR r.marketId = :marketId) "
        + "AND (:sellingEntityId IS NULL OR r.sellingEntityId = :sellingEntityId) "
        + "GROUP BY r.status")
    List<Object[]> summaryScoped(@Param("tenantId") String tenantId,
                                 @Param("maisonId") String maisonId,
                                 @Param("marketId") String marketId,
                                 @Param("sellingEntityId") String sellingEntityId);
}
