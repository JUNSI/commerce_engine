package com.deepcommerce.apps.integration.masterdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local/dev-only synthetic external master-data projection seed.
 *
 * <p>Runs only when {@code ce.synthetic.enabled=true} (default false). Every row is marked
 * source SYNTHETIC_SEED so projections remain explicitly distinct from real SAP/CRM/OMS sync,
 * and metrics that the external owners have not supplied are omitted rather than fabricated.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MasterDataSyntheticSeeder {

    private static final String SOURCE = "SYNTHETIC_SEED";
    private static final String VERSION = "synthetic-v1";

    private final MasterDataProjectionRepository repository;
    private final ObjectMapper objectMapper;

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seedWhenEnabled() {
        if (!syntheticEnabled) {
            return;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.addAll(maison("maison-a", "cartier", "Cartier (Synthetic)", "SE-CARTIER-CN", "MERCH-CARTIER",
            "STORE-SH-001", "SH001", "Synthetic Cartier Plaza 66",
            "STORE-WEB-001", "WEB-CARTIER", "Synthetic Cartier Online",
            "STORE-CRC-001", "CRC-CARTIER", "Synthetic Cartier Client Service",
            "SYN-CUST-REG-1001", "SYN-CUST-VIC-1001", 1001L));
        rows.addAll(maison("maison-b", "van-cleef", "Van Cleef & Arpels (Synthetic)", "SE-VCA-CN", "MERCH-VCA",
            "STORE-SH-002", "SH002", "Synthetic VCA Shanghai IFC",
            "STORE-WEB-002", "WEB-VCA", "Synthetic VCA Online",
            "STORE-CRC-002", "CRC-VCA", "Synthetic VCA Client Service",
            "SYN-CUST-REG-2001", "SYN-CUST-VIC-2001", 2001L));
        int created = 0;
        for (Map<String, Object> row : rows) {
            String tenantId = String.valueOf(row.get("tenantId"));
            String maisonId = String.valueOf(row.get("maisonId"));
            String domain = String.valueOf(row.get("domain"));
            String sourceId = String.valueOf(row.get("sourceId"));
            if (repository.existsByTenantIdAndMaisonIdAndDomainAndSourceId(tenantId, maisonId, domain, sourceId)) {
                continue;
            }
            MasterDataProjection projection = new MasterDataProjection();
            projection.setTenantId(tenantId);
            projection.setMaisonId(maisonId);
            projection.setDomain(domain);
            projection.setSourceSystem(SOURCE);
            projection.setSourceId(sourceId);
            projection.setEntityVersion(VERSION);
            projection.setPayloadJson(writeJson(row.get("payload")));
            projection.setSyncStatus("SYNCED");
            projection.setSyncedAt(LocalDateTime.now());
            repository.save(projection);
            created++;
        }
        if (created > 0) {
            log.info("[Synthetic] Integration master-data projection seed created {} rows (source={})", created, SOURCE);
        }
    }

    private List<Map<String, Object>> maison(String tenantId, String brandId, String brandName,
                                             String sellingEntityId, String merchantPrefix,
                                             String retailId, String retailCode, String retailName,
                                             String webId, String webCode, String webName,
                                             String crcId, String crcCode, String crcName,
                                             String regCustomer, String vicCustomer, long baseId) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String maisonId = tenantId;
        rows.add(row(tenantId, maisonId, "maison", maisonId, mapOf(
            "tenantId", tenantId, "maisonId", maisonId, "brandId", brandId, "brandName", brandName,
            "channels", List.of("web", "crc", "retail"), "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "selling_entity", sellingEntityId, mapOf(
            "id", sellingEntityId, "legalName", brandName + " Trading Entity (Synthetic)",
            "currency", "CNY", "tenantId", tenantId, "maisonId", maisonId,
            "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "customer", regCustomer, mapOf(
            "customerId", regCustomer, "type", "registered", "tier", "gold",
            "displayName", "Synthetic Registered Client " + brandName, "maisonId", maisonId,
            "brandId", brandId, "marketId", "CN", "currency", "CNY",
            "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "customer", vicCustomer, mapOf(
            "customerId", vicCustomer, "type", "vic", "tier", "vic",
            "displayName", "Synthetic VIC Client " + brandName, "maisonId", maisonId,
            "brandId", brandId, "marketId", "CN", "currency", "CNY",
            "synthetic", true, "source", SOURCE)));
        rows.add(storeRow(tenantId, maisonId, brandId, sellingEntityId, retailId, retailCode, retailName,
            "Shanghai", "retail"));
        rows.add(storeRow(tenantId, maisonId, brandId, sellingEntityId, webId, webCode, webName,
            "Online", "web"));
        rows.add(storeRow(tenantId, maisonId, brandId, sellingEntityId, crcId, crcCode, crcName,
            "Shanghai", "crc"));
        rows.add(row(tenantId, maisonId, "merchant", merchantPrefix + "-ALIPAY", mapOf(
            "id", merchantPrefix + "-ALIPAY", "provider", "ALIPAY", "paymentMethod", "ALIPAY",
            "sellingEntityId", sellingEntityId, "tenantId", tenantId, "maisonId", maisonId,
            "currency", "CNY", "simulated", true, "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "merchant", merchantPrefix + "-WECHAT", mapOf(
            "id", merchantPrefix + "-WECHAT", "provider", "WECHAT_PAY", "paymentMethod", "WECHAT_PAY",
            "sellingEntityId", sellingEntityId, "tenantId", tenantId, "maisonId", maisonId,
            "currency", "CNY", "simulated", true, "synthetic", true, "source", SOURCE)));
        rows.add(productRow(tenantId, maisonId, brandId, baseId + 10, "RING-001", "RING Solitaire", "128000.00"));
        rows.add(productRow(tenantId, maisonId, brandId, baseId + 11, "NECK-001", "Necklace Iconic", "52000.00"));
        rows.add(productRow(tenantId, maisonId, brandId, baseId + 12, "WATCH-001", "Watch Classic", "88000.00"));
        rows.add(productRow(tenantId, maisonId, brandId, baseId + 13, "BAG-001", "Leather Bag", "25000.00"));
        rows.add(row(tenantId, maisonId, "campaign", String.valueOf(baseId + 100), mapOf(
            "id", baseId + 100, "code", "CMP-SYN-" + baseId, "name", "Synthetic " + brandName + " Preview",
            "type", "PERCENTAGE", "discountValue", 10, "status", "ACTIVE",
            "campaignType", "PREVIEW", "accessType", "VIP", "approvalStage", "PUBLISHED",
            "startAt", "2026-12-01T00:00:00", "endAt", "2027-01-31T23:59:59",
            "channels", "web,retail", "applicableBoutiques", retailCode + "," + webCode,
            "campaignManager", "Synthetic Campaign Manager", "brandDirector", "Synthetic Brand Director",
            "description", "Synthetic external CRM/marketing campaign projection (no performance metrics supplied)",
            "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "campaign", String.valueOf(baseId + 101), mapOf(
            "id", baseId + 101, "code", "CMP-SYN-DRAFT-" + baseId,
            "name", "Synthetic " + brandName + " Private Salon",
            "type", "FIXED_AMOUNT", "discountValue", 500, "status", "INACTIVE",
            "campaignType", "PRIVATE_SALON", "accessType", "INVITED", "approvalStage", "DRAFT",
            "startAt", "2027-02-01T00:00:00", "endAt", "2027-02-28T23:59:59",
            "channels", "retail", "applicableBoutiques", retailCode,
            "campaignManager", "Synthetic Campaign Manager", "brandDirector", "Synthetic Brand Director",
            "description", "Synthetic draft campaign projection",
            "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "care_ticket", String.valueOf(baseId + 500), mapOf(
            "id", baseId + 500, "ticketNo", "TKT-SYN-" + baseId, "orderNo", "ORD-SYN-" + baseId,
            "customerId", regCustomer, "type", "Return", "status", "Open", "priority", "P2",
            "subject", "Synthetic after-sales ticket " + brandName,
            "description", "Synthetic external CRM care ticket projection",
            "assignedTo", "Synthetic Advisor", "returnReason", "Size",
            "refundStatus", null, "syncState", "SYNCED", "syncDiffs", List.of(),
            "createdAt", "2026-12-20T09:00:00", "updatedAt", "2026-12-20T09:30:00",
            "synthetic", true, "source", SOURCE)));
        rows.add(row(tenantId, maisonId, "care_ticket", String.valueOf(baseId + 501), mapOf(
            "id", baseId + 501, "ticketNo", "TKT-SYN-" + (baseId + 1), "orderNo", "ORD-SYN-" + (baseId + 1),
            "customerId", vicCustomer, "type", "Complaint", "status", "InProgress", "priority", "P1",
            "subject", "Synthetic VIC follow-up " + brandName,
            "description", "Synthetic external CRM care ticket projection",
            "assignedTo", "Synthetic Advisor", "returnReason", null,
            "refundStatus", null, "syncState", "SYNCED", "syncDiffs", List.of(),
            "createdAt", "2026-12-20T10:00:00", "updatedAt", "2026-12-20T10:30:00",
            "synthetic", true, "source", SOURCE)));
        return rows;
    }

    private Map<String, Object> storeRow(String tenantId, String maisonId, String brandId,
                                         String sellingEntityId, String storeId, String code, String name,
                                         String city, String channel) {
        return row(tenantId, maisonId, "store", storeId, mapOf(
            "id", storeId, "code", code, "boutiqueCode", code, "semCode", code,
            "crmCode", code, "name", name, "city", city, "country", "CN",
            "address", name, "channel", channel, "sellingEntityId", sellingEntityId,
            "brandId", brandId, "maisonId", maisonId, "marketId", "CN", "currency", "CNY",
            "pickup", true, "bsaod", false, "services", "", "assortments", "",
            "geoLat", 31.23, "geoLng", 121.47, "leadTime", 2, "active", true,
            "synthetic", true, "source", SOURCE));
    }

    private Map<String, Object> productRow(String tenantId, String maisonId, String brandId,
                                           long id, String sku, String name, String price) {
        return row(tenantId, maisonId, "product", sku, mapOf(
            "id", id, "sku", sku, "name", name, "productName", name, "category", "Jewelry",
            "price", new java.math.BigDecimal(price), "unitPrice", new java.math.BigDecimal(price),
            "status", "ACTIVE", "brand", brandId,
            "description", "Synthetic product projection",
            "createdAt", "2026-12-01T00:00:00", "updatedAt", "2026-12-20T00:00:00",
            "availableQty", 10, "reservedQty", 0, "lockedQty", 0,
            "reservationCount", 0, "warehouseCount", 1,
            "synthetic", true, "source", SOURCE));
    }

    private Map<String, Object> row(String tenantId, String maisonId, String domain,
                                    String sourceId, Map<String, Object> payload) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("tenantId", tenantId);
        row.put("maisonId", maisonId);
        row.put("domain", domain);
        row.put("sourceId", sourceId);
        row.put("payload", payload);
        return row;
    }

    private Map<String, Object> mapOf(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return map;
    }

    private String writeJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize synthetic projection payload", e);
        }
    }
}
