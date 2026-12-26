package com.deepcommerce.order.domain.ownership;

import org.springframework.data.repository.Repository;

/** Reads require the application-level ownership filter. */
public interface OrderOwnershipRepository extends Repository<OrderOwnership, Long> {
    OrderOwnership save(OrderOwnership ownership);
}
