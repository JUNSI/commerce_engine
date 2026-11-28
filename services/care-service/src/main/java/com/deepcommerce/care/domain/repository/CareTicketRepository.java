package com.deepcommerce.care.domain.repository;

import com.deepcommerce.care.domain.entity.CareTicket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CareTicketRepository extends JpaRepository<CareTicket, Long> {
    List<CareTicket> findByStatus(String status);
    List<CareTicket> findByOrderNo(String orderNo);
}
