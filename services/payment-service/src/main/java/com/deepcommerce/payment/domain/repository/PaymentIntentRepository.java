package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.PaymentIntent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentIntentRepository extends JpaRepository<PaymentIntent, Long> {
    Optional<PaymentIntent> findByTenantIdAndIntentNo(String tenantId, String intentNo);
    Optional<PaymentIntent> findByTenantIdAndIdempotencyKey(String tenantId, String idempotencyKey);
    Optional<PaymentIntent> findFirstByTenantIdAndPaymentNoOrderByCreatedAtDesc(String tenantId, String paymentNo);
    List<PaymentIntent> findByTenantIdOrderByCreatedAtDesc(String tenantId);
    List<PaymentIntent> findByTenantIdAndQuoteNoOrderByCreatedAtDesc(String tenantId, String quoteNo);
    List<PaymentIntent> findByTenantIdAndOrderNoOrderByCreatedAtDesc(String tenantId, String orderNo);

    @Query("select i from PaymentIntent i where i.tenantId = :tenantId "
        + "and (:quoteNo is null or i.quoteNo = :quoteNo) "
        + "and (:orderNo is null or i.orderNo = :orderNo) "
        + "and (:status is null or i.status = :status) "
        + "and (:search is null or lower(i.intentNo) like :search "
        + "or lower(coalesce(i.orderNo, '')) like :search "
        + "or lower(coalesce(i.quoteNo, '')) like :search "
        + "or lower(coalesce(i.paymentNo, '')) like :search) "
        + "order by i.createdAt desc")
    List<PaymentIntent> searchIntents(@Param("tenantId") String tenantId,
                                      @Param("quoteNo") String quoteNo,
                                      @Param("orderNo") String orderNo,
                                      @Param("status") String status,
                                      @Param("search") String search);

    @Query("select i.status, count(i), coalesce(sum(i.amount), 0) from PaymentIntent i "
        + "where i.tenantId = :tenantId group by i.status")
    List<Object[]> aggregateByStatus(@Param("tenantId") String tenantId);
}
