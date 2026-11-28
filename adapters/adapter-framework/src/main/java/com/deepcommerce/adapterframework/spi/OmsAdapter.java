package com.deepcommerce.adapterframework.spi;

import java.util.Map;

public interface OmsAdapter {
    String vendor();
    String handoff(Map<String, Object> order);
    String cancel(String orderNo);
    String queryStatus(String orderNo);
    String allocate(String orderNo);
    String ship(String orderNo, String trackingNo);
    String returnOrder(String orderNo, String reason);
    String health();
}
