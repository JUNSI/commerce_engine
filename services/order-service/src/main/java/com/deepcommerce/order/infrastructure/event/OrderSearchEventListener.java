package com.deepcommerce.order.infrastructure.event;

import com.deepcommerce.order.domain.entity.Order;
import com.deepcommerce.order.domain.search.OrderDocument;
import com.deepcommerce.order.domain.search.OrderSearchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderSearchEventListener {
    private final OrderSearchRepository searchRepository;
    private final org.springframework.context.ApplicationEventPublisher events;

    public void afterCommit(Order order) {
        events.publishEvent(order);
    }

    @TransactionalEventListener
    public void onOrderSaved(Order order) {
        syncToElasticsearch(order);
    }

    public void syncToElasticsearch(Order order) {
        try {
            OrderDocument doc = new OrderDocument();
            doc.setId(order.getId());
            doc.setOrderNo(order.getOrderNo());
            doc.setExternalOrderNumber(order.getExternalOrderNumber());
            doc.setChannel(order.getChannel());
            doc.setStatus(order.getStatus());
            doc.setCustomerId(order.getCustomerId());
            doc.setCustomerExternalId(order.getCustomerExternalId());
            doc.setTotalAmount(order.getTotalAmount());
            doc.setCurrency(order.getCurrency());
            doc.setRiskDecision(order.getRiskDecision());
            doc.setEcomManagerDecision(order.getEcomManagerDecision());
            doc.setCreatedAt(order.getCreatedAt());
            searchRepository.save(doc);
            log.debug("Synced order {} to ES", order.getOrderNo());
        } catch (Exception e) {
            log.error("Failed to sync order {} to ES", order.getOrderNo(), e);
        }
    }

    public void deleteFromElasticsearch(Long orderId) {
        try {
            searchRepository.deleteById(orderId);
            log.debug("Deleted order {} from ES", orderId);
        } catch (Exception e) {
            log.error("Failed to delete order {} from ES", orderId, e);
        }
    }
}
