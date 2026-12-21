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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    @Test
    void aggregatesScopedSalesContextFromExternalProjection() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        when(repository.findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc("maison-a", "maison-a"))
            .thenReturn(List.of(
                row("maison", "maison-a", "{\"maisonId\":\"maison-a\",\"brandId\":\"cartier\"}"),
                row("customer", "C1", "{\"customerId\":\"C1\",\"displayName\":\"Client A\"}"),
                row("store", "S1", "{\"id\":\"S1\",\"code\":\"SH001\",\"channel\":\"retail\"}"),
                row("product", "RING-001", "{\"sku\":\"RING-001\",\"unitPrice\":1000}"),
                row("seller", "ignored", "{}"),
                row("selling_entity", "SE1", "{\"id\":\"SE1\",\"currency\":\"CNY\"}"),
                row("merchant", "M1", "{\"id\":\"M1\",\"paymentMethod\":\"ALIPAY\"}")
            ));

        MasterDataProjectionService service = new MasterDataProjectionService(repository, new ObjectMapper());
        Map<String, Object> result = service.salesContext();

        assertThat(result.get("source")).isEqualTo("INTEGRATION_PROJECTION");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> maisons = (List<Map<String, Object>>) result.get("maisons");
        assertThat(maisons).hasSize(1);
        assertThat(maisons.get(0).get("identities")).asList().hasSize(1);
        assertThat(maisons.get(0).get("stores")).asList().hasSize(1);
        assertThat(maisons.get(0).get("products")).asList().hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> sync = (Map<String, Object>) result.get("sync");
        assertThat(sync).containsEntry("status", "SYNCED");
        assertThat(sync).containsEntry("itemCount", 7);
    }

    @Test
    void returnsExplicitNotSyncedWhenProjectionEmptyAndRejectsGroupScope() {
        TransactionScopeContext.set(TransactionScope.builder().tenantId("maison-a").maisonId("maison-a").build());
        when(repository.findByTenantIdAndMaisonIdOrderByDomainAscSourceIdAsc("maison-a", "maison-a"))
            .thenReturn(List.of());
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
}
