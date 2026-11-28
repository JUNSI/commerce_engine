package com.deepcommerce.order.application.service;

import com.deepcommerce.order.domain.search.OrderDocument;
import com.deepcommerce.order.domain.search.OrderSearchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderSearchService {
    private final OrderSearchRepository searchRepository;

    public List<OrderDocument> searchByStatus(String status) {
        return searchRepository.findByStatus(status);
    }

    public List<OrderDocument> searchByCustomer(Long customerId) {
        return searchRepository.findByCustomerId(customerId);
    }

    public List<OrderDocument> searchByOrderNo(String orderNo) {
        return searchRepository.findByOrderNo(orderNo);
    }
}
