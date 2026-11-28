package com.deepcommerce.adapterframework.spi;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class AdapterInfo {
    private String vendor;
    private String type;
    private String version;
    private List<String> capabilities;
    private String healthStatus;
    private long lastHeartbeat;
    private double weight;
}
