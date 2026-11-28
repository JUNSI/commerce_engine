package com.deepcommerce.adminbff.domain.adapter;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OmsSwitchHistoryRepository extends JpaRepository<OmsSwitchHistory, Long> {
    List<OmsSwitchHistory> findTop20ByOrderBySwitchedAtDesc();
}
