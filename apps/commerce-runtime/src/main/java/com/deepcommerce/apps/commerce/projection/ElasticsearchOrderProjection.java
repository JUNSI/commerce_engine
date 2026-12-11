package com.deepcommerce.apps.commerce.projection;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Elasticsearch-backed order projection writer.
 * Disabled by default until ES cluster is configured.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "ce.projection.elasticsearch.enabled", havingValue = "true")
public class ElasticsearchOrderProjection {

    public void index(OrderSearchProjection projection) {
        log.debug("Indexing order projection: {}", projection.orderNo());
    }
}
