package com.deepcommerce.payment.domain.repository;

import com.deepcommerce.payment.domain.entity.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
    List<Payment> findByOrderNo(String orderNo);
    List<Payment> findByTenantIdAndOrderNo(String tenantId, String orderNo);
    List<Payment> findByTenantIdAndOrderNoIn(String tenantId, Collection<String> orderNos);
    List<Payment> findByOrderNoIn(Collection<String> orderNos);
    Page<Payment> findByStatus(String status, Pageable pageable);
    Page<Payment> findByTenantId(String tenantId, Pageable pageable);
    Page<Payment> findByTenantIdAndStatus(String tenantId, String status, Pageable pageable);

    @Query("select p from Payment p where (:tenantId is null or p.tenantId = :tenantId) "
        + "and (:status is null or p.status = :status) "
        + "and (:search is null or lower(p.paymentNo) like :search "
        + "or lower(coalesce(p.orderNo, '')) like :search) "
        + "order by p.id desc")
    Page<Payment> searchPayments(@Param("tenantId") String tenantId,
                                 @Param("status") String status,
                                 @Param("search") String search,
                                 Pageable pageable);
    List<Payment> findByTenantIdAndParentId(String tenantId, Long parentId);
    List<Payment> findByParentId(Long parentId);
    java.util.Optional<Payment> findByPaymentNo(String paymentNo);
    List<Payment> findByStatusAndExpiredAtBefore(String status, LocalDateTime before);
}
