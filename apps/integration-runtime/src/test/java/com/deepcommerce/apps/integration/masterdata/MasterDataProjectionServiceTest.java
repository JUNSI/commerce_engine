package com.deepcommerce.apps.integration.masterdata;

import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScopeContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MasterDataProjectionServiceTest {

    @Mock MasterDataProjectionRepository repository;

    @AfterEach
    void clear() {
        TransactionScopeContext.clear();
    }

    private MasterDataProjection row(String domain, String sourceId, String payload) {
        MasterDataProjection row = new MasterDataProjection();
        row.setTenantId("maison-a");
        row.setMaisonId("maison-a");
        row.setDomain(domain);
        row.setSourceSystem("SAP");
        row.setSourceId(sourceId);
        row.setEntityVersion("v1");
        row.setPayloadJson(payload);
        row.setSyncStatus("SYNCED");
        row.setSyncedAt(LocalDateTime.now());
        return row;
    }

    private void stubBounded(List<MasterDataProjection> maisons, List<MasterDataProjection> customers,
                             List<MasterDataProjection> stores, List<MasterDataProjection> products,
                             List<MasterDataProjection> sellingEntities, List<MasterDataProjection> merchants) {
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "maison"))
            .thenReturn(maisons);
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "customer"))
            .thenReturn(customers);
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "store"))
            .thenReturn(stores);
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "product"))
            .thenReturn(products);
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "selling_entity"))
            .thenReturn(sellingEntities);
        when(repository.findTop20ByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "merchant"))
            .thenReturn(merchants);
    }

    @Test
    void aggregatesBoundedScopedSalesContextFromExternalProjection() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        stubBounded(
            List.of(row("maison", "maison-a", "{\"maisonId\":\"maison-a\",\"brandId\":\"cartier\"}")),
            List.of(row("customer", "C1", "{\"customerId\":\"C1\",\"displayName\":\"Client A\"}")),
            List.of(row("store", "S1", "{\"id\":\"S1\",\"code\":\"SH001\",\"channel\":\"retail\"}")),
            List.of(row("product", "RING-001", "{\"sku\":\"RING-001\",\"unitPrice\":1000}")),
            List.of(row("selling_entity", "SE1", "{\"id\":\"SE1\",\"currency\":\"CNY\"}")),
            List.of(row("merchant", "M1", "{\"id\":\"M1\",\"paymentMethod\":\"ALIPAY\"}"))
        );

        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());
        Map<String, Object> result = service.salesContext();

        assertThat(result.get("source")).isEqualTo("INTEGRATION_PROJECTION");
        assertThat(result.get("bounded")).isEqualTo(true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> maisons = (List<Map<String, Object>>) result.get("maisons");
        assertThat(maisons).hasSize(1);
        assertThat(maisons.get(0).get("identities")).asList().hasSize(1);
        assertThat(maisons.get(0).get("stores")).asList().hasSize(1);
        assertThat(maisons.get(0).get("products")).asList().hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> sync = (Map<String, Object>) result.get("sync");
        assertThat(sync).containsEntry("status", "SYNCED");
        assertThat(sync).containsEntry("itemCount", 6);
        // Sales context must never load the entire external projection.
        verify(repository, org.mockito.Mockito.never())
            .findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc("maison-a", "maison-a");
    }

    @Test
    void returnsExplicitNotSyncedWhenProjectionEmptyAndRejectsGroupScope() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        stubBounded(List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());
        Map<String, Object> empty = service.salesContext();
        assertThat((List<?>) empty.get("maisons")).isEmpty();
        @SuppressWarnings("unchecked")
        Map<String, Object> sync = (Map<String, Object>) empty.get("sync");
        assertThat(sync).containsEntry("status", "NOT_SYNCED");

        TransactionScopeContext.set(TransactionScope.builder().tenantId("group").maisonId("group").build());
        assertThatThrownBy(service::salesContext).isInstanceOf(DcException.class);
    }

    @Test
    void normalizesDomainAliasesForCampaignsAndCareTickets() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        when(repository.findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "campaign"))
            .thenReturn(List.of(row("campaign", "C1", "{\"code\":\"CMP-1\"}")));
        when(repository.findByTenantIdAndMaisonIdAndDomainOrderBySourceIdAsc("maison-a", "maison-a", "care_ticket"))
            .thenReturn(List.of(row("care_ticket", "T1", "{\"ticketNo\":\"TKT-1\"}")));
        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());

        Map<String, Object> campaign = service.domain("campaigns");
        Map<String, Object> care = service.domain("care-tickets");
        assertThat(campaign.get("domain")).isEqualTo("campaign");
        assertThat(care.get("domain")).isEqualTo("care_ticket");
        assertThat((List<?>) campaign.get("items")).hasSize(1);
        assertThat((List<?>) care.get("items")).hasSize(1);
    }

    @Test
    void pagedDomainSearchUsesServerFilteringAndChannelPattern() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        MasterDataProjection row = row("store", "STORE-WEB-001",
            "{\"id\":\"STORE-WEB-001\",\"code\":\"WEB-CARTIER\",\"channel\":\"web\"}");
        when(repository.searchDomain(eq("maison-a"), eq("maison-a"), eq("store"),
            eq("%cartier%"), eq("%\"channel\":\"web\"%"), eq("%\"channel\": \"web\"%"), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 20), 41));
        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());

        Map<String, Object> result = service.domain("stores", "Cartier", "WEB", 0, 20);
        assertThat(result.get("domain")).isEqualTo("store");
        assertThat(result.get("total")).isEqualTo(41L);
        assertThat(result.get("page")).isEqualTo(0);
        assertThat(result.get("size")).isEqualTo(20);
        assertThat(result.get("hasNext")).isEqualTo(true);
        assertThat((List<?>) result.get("items")).hasSize(1);
        verify(repository).searchDomain(eq("maison-a"), eq("maison-a"), eq("store"),
            eq("%cartier%"), eq("%\"channel\":\"web\"%"), eq("%\"channel\": \"web\"%"), any(Pageable.class));
    }

    @Test
    void statusSummarizesDomainsAndExplicitlyMarksSyntheticSource() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        MasterDataProjection synthetic = row("store", "S1", "{\"id\":\"S1\"}");
        synthetic.setSourceSystem("SYNTHETIC_SEED");
        MasterDataProjection customer = row("customer", "C1", "{\"customerId\":\"C1\"}");
        when(repository.findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc("maison-a", "maison-a"))
            .thenReturn(List.of(customer, synthetic));
        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());

        Map<String, Object> status = service.status();
        assertThat(status.get("totalRecords")).isEqualTo(2);
        assertThat(status.get("status")).isEqualTo("SYNTHETIC_ONLY");
        assertThat((List<?>) status.get("domains")).hasSize(2);
        assertThat((List<String>) status.get("sources")).contains("SAP", "SYNTHETIC_SEED");
        assertThat(status.get("lastSyncedAt")).isNotNull();
    }

    @Test
    void pagedDomainSearchWithoutFiltersKeepsNullPatterns() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        when(repository.searchDomain(eq("maison-a"), eq("maison-a"), eq("customer"),
            isNull(), isNull(), isNull(), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(row("customer", "C1", "{\"customerId\":\"C1\"}"))));
        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());
        Map<String, Object> result = service.domain("customers", null, null, 0, 200);
        assertThat(result.get("size")).isEqualTo(100);
        assertThat(result.get("total")).isEqualTo(1L);
    }
}
