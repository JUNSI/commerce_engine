package com.deepcommerce.cart.domain.repository;

import com.deepcommerce.cart.domain.entity.CartLineLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CartLineLinkRepository extends JpaRepository<CartLineLink, Long> {
    List<CartLineLink> findByMasterCartId(String masterCartId);
    List<CartLineLink> findByCheckoutCartId(String checkoutCartId);
    List<CartLineLink> findByMasterCartIdAndMasterLineId(String masterCartId, String masterLineId);
}
