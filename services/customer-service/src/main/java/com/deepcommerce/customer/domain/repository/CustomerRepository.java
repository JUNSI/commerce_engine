package com.deepcommerce.customer.domain.repository;

import com.deepcommerce.customer.domain.entity.Customer;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, Long> {
    Optional<Customer> findByCustomerNo(String customerNo);

    @Query("SELECT c FROM Customer c WHERE c.email LIKE %:q% OR c.mobile LIKE %:q% OR c.name LIKE %:q% ORDER BY CASE WHEN c.tier = 'VIP' THEN 0 ELSE 1 END")
    List<Customer> searchByKeyword(@Param("q") String q, Pageable pageable);
}
