package com.deepcommerce.adapterframework.spi;

import lombok.Builder;
import lombok.Data;

import java.util.Map;

@Data
@Builder
public class AdapterContext {
    private String vendor;
    private String operation;
    private Map<String, Object> payload;
    private String traceId;
}
