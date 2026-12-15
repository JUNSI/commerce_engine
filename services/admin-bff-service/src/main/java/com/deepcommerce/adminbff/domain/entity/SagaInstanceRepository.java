package com.deepcommerce.adminbff.domain.entity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;
import java.util.Optional;

@Repository
public interface SagaInstanceRepository extends JpaRepository<SagaInstance, Long> {
    List<SagaInstance> findByOrderNo(String orderNo);
    List<SagaInstance> findByStatusOrderByCreatedAtDesc(String status);
    Optional<SagaInstance> findByOrderNoAndStatusIn(String orderNo, List<String> statuses);
    interface LinkedSaga {
        SagaInstance getInstance();
        String getLinkedNumber();
        String getChannel();
    }

    @Query("""
            select s as instance, o.orderNo as linkedNumber, o.channel as channel
            from SagaInstance s join OrderEntity o on s.orderNo = o.orderNo
            where o.channel in :channels and (:status is null or s.status = :status)
            and (:number is null or s.orderNo = :number)
            order by s.createdAt desc, s.id desc
            """)
    List<LinkedSaga> findLinked(@Param("channels") Set<String> channels,
            @Param("status") String status, @Param("number") String number);
    long countByStatus(String status);
}
