package com.deepcommerce.adapterframework.spi;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AdapterRegistry {
    private final Map<String, OmsAdapter> omsAdapters = new ConcurrentHashMap<>();
    private final Map<String, PayAdapter> payAdapters = new ConcurrentHashMap<>();
    private final Map<String, LogiAdapter> logiAdapters = new ConcurrentHashMap<>();
    private final Map<String, CrmAdapter> crmAdapters = new ConcurrentHashMap<>();
    private final Map<String, AdapterInfo> adapterInfos = new ConcurrentHashMap<>();

    public void registerOms(OmsAdapter adapter) {
        omsAdapters.put(adapter.vendor(), adapter);
        adapterInfos.put(adapter.vendor(), AdapterInfo.builder()
                .vendor(adapter.vendor())
                .type("OMS")
                .version("0.1.0")
                .capabilities(List.of("handoff", "cancel", "queryStatus", "allocate", "ship", "returnOrder"))
                .healthStatus("UP")
                .lastHeartbeat(System.currentTimeMillis())
                .weight(1.0)
                .build());
    }

    public void registerPay(PayAdapter adapter) {
        payAdapters.put(adapter.provider(), adapter);
        adapterInfos.put(adapter.provider(), AdapterInfo.builder()
                .vendor(adapter.provider())
                .type("PAYMENT")
                .version("0.1.0")
                .capabilities(List.of("create", "query", "refund", "close"))
                .healthStatus("UP")
                .lastHeartbeat(System.currentTimeMillis())
                .weight(1.0)
                .build());
    }

    public void registerLogi(LogiAdapter adapter) {
        logiAdapters.put(adapter.provider(), adapter);
        adapterInfos.put(adapter.provider(), AdapterInfo.builder()
                .vendor(adapter.provider())
                .type("LOGISTICS")
                .version("0.1.0")
                .capabilities(List.of("createWaybill", "queryTracking", "cancel"))
                .healthStatus("UP")
                .lastHeartbeat(System.currentTimeMillis())
                .weight(1.0)
                .build());
    }

    public void registerCrm(CrmAdapter adapter) {
        crmAdapters.put(adapter.vendor(), adapter);
        adapterInfos.put(adapter.vendor(), AdapterInfo.builder()
                .vendor(adapter.vendor())
                .type("CRM")
                .version("0.1.0")
                .capabilities(List.of("syncContact", "queryContact", "deleteContact",
                        "addTags", "removeTags", "queryTags",
                        "sendCampaign", "trackEvent"))
                .healthStatus("UP")
                .lastHeartbeat(System.currentTimeMillis())
                .weight(1.0)
                .build());
    }

    public OmsAdapter getOms(String vendor) {
        return omsAdapters.get(vendor);
    }

    public List<String> listOmsVendors() {
        return List.copyOf(omsAdapters.keySet());
    }

    public PayAdapter getPay(String provider) {
        return payAdapters.get(provider);
    }

    public List<String> listPayProviders() {
        return List.copyOf(payAdapters.keySet());
    }

    public LogiAdapter getLogi(String provider) {
        return logiAdapters.get(provider);
    }

    public List<String> listLogiProviders() {
        return List.copyOf(logiAdapters.keySet());
    }

    public CrmAdapter getCrm(String vendor) {
        return crmAdapters.get(vendor);
    }

    public List<String> listCrmVendors() {
        return List.copyOf(crmAdapters.keySet());
    }

    public List<AdapterInfo> listAll() {
        return new ArrayList<>(adapterInfos.values());
    }

    public AdapterInfo getInfo(String vendor) {
        return adapterInfos.get(vendor);
    }

    public void updateWeight(String vendor, double weight) {
        AdapterInfo info = adapterInfos.get(vendor);
        if (info != null) {
            info.setWeight(weight);
        }
    }

    public void updateHealth(String vendor, String health) {
        AdapterInfo info = adapterInfos.get(vendor);
        if (info != null) {
            info.setHealthStatus(health);
            info.setLastHeartbeat(System.currentTimeMillis());
        }
    }
}
