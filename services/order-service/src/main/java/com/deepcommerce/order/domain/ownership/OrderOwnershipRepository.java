package com.deepcommerce.order.domain.ownership;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface OrderOwnershipRepository extends JpaRepository<OrderOwnership, Long> {
    Optional<OrderOwnership> findByOrderId(Long orderId);
    Optional<OrderOwnership> findByOrderNo(String orderNo);
}
