package com.deepcommerce.adminbff.domain.care;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CareTicketRepository extends JpaRepository<CareTicket, Long> {
    List<CareTicket> findByStatusOrderByCreatedAtDesc(String status);
    List<CareTicket> findByOrderByCreatedAtDesc();
    long countByStatus(String status);
}
