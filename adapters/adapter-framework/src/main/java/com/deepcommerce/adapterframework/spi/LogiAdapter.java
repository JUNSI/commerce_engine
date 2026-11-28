package com.deepcommerce.adapterframework.spi;

public interface LogiAdapter {
    String provider();
    String createWaybill(Object request);
    String queryTracking(String trackingNo);
    String cancelWaybill(String waybillNo);
    String health();
}
