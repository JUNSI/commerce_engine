package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByCartId(Long cartId);
    List<CartItem> findByCartIdAndLineStatus(Long cartId, String lineStatus);
    List<CartItem> findByLineIdIn(List<String> lineIds);
}
