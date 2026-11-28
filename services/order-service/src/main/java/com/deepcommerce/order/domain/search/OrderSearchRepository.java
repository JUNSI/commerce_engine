package com.deepcommerce.order.domain.search;

import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderSearchRepository extends ElasticsearchRepository<OrderDocument, Long> {
    List<OrderDocument> findByStatus(String status);
    List<OrderDocument> findByCustomerId(Long customerId);
    List<OrderDocument> findByOrderNo(String orderNo);
}
