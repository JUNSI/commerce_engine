package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.Cart;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {
    Optional<Cart> findByCartNo(String cartNo);
    Page<Cart> findByTypeAndChannel(String type, String channel, Pageable pageable);
    Page<Cart> findByCustomerId(String customerId, Pageable pageable);
    Page<Cart> findByPaymentState(String paymentState, Pageable pageable);
    Page<Cart> findByMasterCartId(String masterCartId, Pageable pageable);
}
