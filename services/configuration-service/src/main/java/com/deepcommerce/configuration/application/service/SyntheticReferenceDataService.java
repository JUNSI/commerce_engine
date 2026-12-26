package com.deepcommerce.configuration.application.service;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Authoritative non-production synthetic reference data (VS-05). Every record is marked
 * synthetic and carries its ownership tuple, source and seed version. Data is deterministic
 * and generated from code only, so repeated initialization never duplicates records and no
 * real customer data or production credentials are required.
 */
@Service
@RequiredArgsConstructor
public class SyntheticReferenceDataService {

    public static final String SEED_VERSION = "synthetic-v1.1";
    public static final String SOURCE = "SYNTHETIC_SEED";
    public static final String PRICE_SOURCE = "SYNTHETIC_PRICE_BOOK";
    public static final String PRICE_VERSION = "synthetic-v1";

    @Value("${ce.synthetic.enabled:false}")
    private boolean syntheticEnabled;

    public Map<String, Object> referenceData(String tenantFilter, boolean includeAll) {
        if (!syntheticEnabled) {
            throw new DcException(DcErrorCode.NOT_FOUND, "Synthetic reference data is disabled");
        }
        List<Map<String, Object>> allMaisons = List.of(maisonA(), maisonB());
        List<Map<String, Object>> selected = new ArrayList<>();
        for (Map<String, Object> maison : allMaisons) {
            String tenantId = String.valueOf(maison.get("tenantId"));
            if (includeAll || (tenantFilter != null && tenantFilter.equals(tenantId))) {
                selected.add(maison);
            }
        }
        if (selected.isEmpty() && !includeAll) {
            throw new DcException(DcErrorCode.FORBIDDEN, "Synthetic reference data is not available for this workspace");
        }
        List<Map<String, Object>> products = List.of(
            product("RING-001", "RING Solitaire", "128000.00"),
            product("NECK-001", "Necklace Iconic", "52000.00"),
            product("WATCH-001", "Watch Classic", "88000.00"),
            product("BAG-001", "Leather Bag", "25000.00"),
            product("SKU-001", "Synthetic Product 001", "199.00"),
            product("SKU-002", "Synthetic Product 002", "299.00")
        );
        List<Map<String, Object>> ownershipFacts = new ArrayList<>();
        for (Map<String, Object> maison : selected) {
            String tenantId = String.valueOf(maison.get("tenantId"));
            String maisonId = String.valueOf(maison.get("maisonId"));
            String brandId = String.valueOf(maison.get("brandId"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> sellingEntities = (List<Map<String, Object>>) maison.get("sellingEntities");
            String sellingEntityId = sellingEntities.isEmpty() ? null : String.valueOf(sellingEntities.get(0).get("id"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> stores = (List<Map<String, Object>>) maison.get("stores");
            String primaryStoreId = stores.isEmpty() ? null : String.valueOf(stores.get(0).get("id"));
            ownershipFacts.add(ownershipFact("maison", maisonId, tenantId, maisonId, sellingEntityId, null, brandId));
            for (Map<String, Object> store : stores) {
                ownershipFacts.add(ownershipFact("store", String.valueOf(store.get("id")),
                    tenantId, maisonId, sellingEntityId, String.valueOf(store.get("id")), brandId));
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> identities = (List<Map<String, Object>>) maison.get("identities");
            for (Map<String, Object> identity : identities) {
                ownershipFacts.add(ownershipFact("customerIdentity", String.valueOf(identity.get("customerId")),
                    tenantId, maisonId, sellingEntityId, primaryStoreId, brandId));
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> merchants = (List<Map<String, Object>>) maison.get("merchants");
            for (Map<String, Object> merchant : merchants) {
                ownershipFacts.add(ownershipFact("merchant", String.valueOf(merchant.get("id")),
                    tenantId, maisonId, sellingEntityId, primaryStoreId, brandId));
            }
            ownershipFacts.add(ownershipFact("connectorBinding", "oms",
                tenantId, maisonId, sellingEntityId, primaryStoreId, brandId));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("seedVersion", SEED_VERSION);
        result.put("syntheticOnly", true);
        result.put("source", SOURCE);
        result.put("channels", List.of("web", "crc", "retail"));
        result.put("maisons", selected);
        result.put("products", products);
        result.put("ownershipFacts", ownershipFacts);
        result.put("cleanup", Map.of(
            "mode", "environment-reset",
            "localH2", "scripts/run-local-h2-verify.sh stop && scripts/run-local-h2-verify.sh start",
            "rule", "Synthetic records are marked synthetic=true and must never be mixed with real customer data or production credentials"));
        return result;
    }

    private Map<String, Object> maisonA() {
        return maison("maison-a", "maison-a", "cartier", "Cartier (Synthetic)",
            "SE-CARTIER-CN", "MERCH-CARTIER",
            "oms-baison", "OMS-Baison", "2.1.0",
            List.of(
                store("STORE-SH-001", "SH001", "Synthetic Cartier Plaza 66", "Shanghai", "retail", "SE-CARTIER-CN", "cartier", "maison-a"),
                store("STORE-WEB-001", "WEB-CARTIER", "Synthetic Cartier Online", "Online", "web", "SE-CARTIER-CN", "cartier", "maison-a"),
                store("STORE-CRC-001", "CRC-CARTIER", "Synthetic Cartier Client Service", "Shanghai", "crc", "SE-CARTIER-CN", "cartier", "maison-a")
            ),
            List.of(
                identity("SYN-CUST-REG-1001", "registered", "gold", "Synthetic Registered Client A", "maison-a", "cartier"),
                identity("SYN-CUST-VIC-1001", "vic", "vic", "Synthetic VIC Client A", "maison-a", "cartier")
            )
        );
    }

    private Map<String, Object> maisonB() {
        return maison("maison-b", "maison-b", "van-cleef", "Van Cleef & Arpels (Synthetic)",
            "SE-VCA-CN", "MERCH-VCA",
            "oms-baozun", "OMS-Baozun", "1.8.3",
            List.of(
                store("STORE-SH-002", "SH002", "Synthetic VCA Shanghai IFC", "Shanghai", "retail", "SE-VCA-CN", "van-cleef", "maison-b"),
                store("STORE-WEB-002", "WEB-VCA", "Synthetic VCA Online", "Online", "web", "SE-VCA-CN", "van-cleef", "maison-b"),
                store("STORE-CRC-002", "CRC-VCA", "Synthetic VCA Client Service", "Shanghai", "crc", "SE-VCA-CN", "van-cleef", "maison-b")
            ),
            List.of(
                identity("SYN-CUST-REG-2001", "registered", "gold", "Synthetic Registered Client B", "maison-b", "van-cleef"),
                identity("SYN-CUST-VIC-2001", "vic", "vic", "Synthetic VIC Client B", "maison-b", "van-cleef")
            )
        );
    }

    private Map<String, Object> maison(String tenantId, String maisonId, String brandId, String brandName,
                                       String sellingEntityId, String merchantPrefix, String omsConnectorId,
                                       String omsName, String omsVersion, List<Map<String, Object>> stores,
                                       List<Map<String, Object>> identities) {
        Map<String, Object> maison = new LinkedHashMap<>();
        maison.put("tenantId", tenantId);
        maison.put("maisonId", maisonId);
        maison.put("brandId", brandId);
        maison.put("brandName", brandName);
        maison.put("channels", List.of("web", "crc", "retail"));
        maison.put("synthetic", true);
        maison.put("source", SOURCE);

        Map<String, Object> sellingEntity = new LinkedHashMap<>();
        sellingEntity.put("id", sellingEntityId);
        sellingEntity.put("legalName", brandName + " Trading Entity (Synthetic)");
        sellingEntity.put("currency", "CNY");
        sellingEntity.put("tenantId", tenantId);
        sellingEntity.put("maisonId", maisonId);
        sellingEntity.put("synthetic", true);
        sellingEntity.put("source", SOURCE);
        maison.put("sellingEntities", List.of(sellingEntity));

        List<Map<String, Object>> merchants = new ArrayList<>();
        merchants.add(merchant(merchantPrefix + "-ALIPAY", "ALIPAY", sellingEntityId, tenantId, maisonId));
        merchants.add(merchant(merchantPrefix + "-WECHAT", "WECHAT_PAY", sellingEntityId, tenantId, maisonId));
        maison.put("merchants", merchants);
        maison.put("stores", stores);
        maison.put("identities", identities);

        Map<String, Object> oms = new LinkedHashMap<>();
        oms.put("connectorId", omsConnectorId);
        oms.put("name", omsName);
        oms.put("version", omsVersion);
        oms.put("bindingType", "oms");
        oms.put("simulated", true);
        oms.put("synthetic", true);
        oms.put("source", SOURCE);
        oms.put("tenantId", tenantId);
        oms.put("maisonId", maisonId);
        maison.put("oms", oms);
        maison.put("products", List.of(
            productRef("RING-001", "RING Solitaire", "128000.00"),
            productRef("NECK-001", "Necklace Iconic", "52000.00"),
            productRef("WATCH-001", "Watch Classic", "88000.00"),
            productRef("BAG-001", "Leather Bag", "25000.00")));
        return maison;
    }

    private Map<String, Object> store(String id, String code, String name, String city, String channel,
                                      String sellingEntityId, String brandId, String maisonId) {
        Map<String, Object> store = new LinkedHashMap<>();
        store.put("id", id);
        store.put("code", code);
        store.put("name", name);
        store.put("city", city);
        store.put("channel", channel);
        store.put("sellingEntityId", sellingEntityId);
        store.put("brandId", brandId);
        store.put("maisonId", maisonId);
        store.put("marketId", "CN");
        store.put("synthetic", true);
        store.put("source", SOURCE);
        return store;
    }

    private Map<String, Object> identity(String customerId, String type, String tier, String displayName,
                                         String maisonId, String brandId) {
        Map<String, Object> identity = new LinkedHashMap<>();
        identity.put("customerId", customerId);
        identity.put("type", type);
        identity.put("tier", tier);
        identity.put("displayName", displayName);
        identity.put("maisonId", maisonId);
        identity.put("brandId", brandId);
        identity.put("marketId", "CN");
        identity.put("synthetic", true);
        identity.put("source", SOURCE);
        return identity;
    }

    private Map<String, Object> merchant(String id, String provider, String sellingEntityId,
                                         String tenantId, String maisonId) {
        Map<String, Object> merchant = new LinkedHashMap<>();
        merchant.put("id", id);
        merchant.put("provider", provider);
        merchant.put("sellingEntityId", sellingEntityId);
        merchant.put("tenantId", tenantId);
        merchant.put("maisonId", maisonId);
        merchant.put("currency", "CNY");
        merchant.put("simulated", true);
        merchant.put("synthetic", true);
        merchant.put("source", SOURCE);
        return merchant;
    }

    private Map<String, Object> product(String sku, String name, String price) {
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("sku", sku);
        product.put("name", name);
        product.put("currency", "CNY");
        product.put("unitPrice", new java.math.BigDecimal(price));
        product.put("priceSource", PRICE_SOURCE);
        product.put("priceVersion", PRICE_VERSION);
        product.put("synthetic", true);
        product.put("source", SOURCE);
        return product;
    }

    private Map<String, Object> productRef(String sku, String name, String price) {
        Map<String, Object> product = product(sku, name, price);
        return product;
    }

    private Map<String, Object> ownershipFact(String resourceType, String resourceId, String tenantId,
                                              String maisonId, String sellingEntityId, String storeId, String brandId) {
        Map<String, Object> fact = new LinkedHashMap<>();
        fact.put("resourceType", resourceType);
        fact.put("resourceId", resourceId);
        fact.put("tenantId", tenantId);
        fact.put("maisonId", maisonId);
        fact.put("sellingEntityId", sellingEntityId);
        fact.put("storeId", storeId);
        fact.put("brandId", brandId);
        fact.put("synthetic", true);
        fact.put("source", SOURCE);
        return fact;
    }
}
