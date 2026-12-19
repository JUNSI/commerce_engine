package com.deepcommerce.cart.domain.ownership;

import org.springframework.data.repository.Repository;

/** Reads require the application-level ownership filter. */
public interface CartOwnershipRepository extends Repository<CartOwnership, Long> {
    CartOwnership save(CartOwnership ownership);
}
