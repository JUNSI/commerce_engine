package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.CartItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByCartId(Long cartId);
    List<CartItem> findByCartIdAndLineStatus(Long cartId, String lineStatus);
    List<CartItem> findByLineIdIn(List<String> lineIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select item from CartItem item where item.cart.id = :cartId order by item.id")
    List<CartItem> lockCartItems(@Param("cartId") long cartId);
}
