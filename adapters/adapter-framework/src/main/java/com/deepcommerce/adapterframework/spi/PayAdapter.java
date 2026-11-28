package com.deepcommerce.adapterframework.spi;

public interface PayAdapter {
    String provider();
    String createPayment(Object request);
    String refund(Object request);
    String health();
}
