package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.CrmProxyController;
import com.deepcommerce.adminbff.application.CrmSyncGateway.*;
import com.deepcommerce.adminbff.domain.adapter.CrmSyncRecordRepository;
import com.deepcommerce.adminbff.infrastructure.security.UserContext;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CrmSyncServiceTest {
    private static final String ROOT = "/admin/api/v1/crm/";
    private static final String RECORDS = ROOT + "crm/sync-records";
    private static final String PRODUCT = RECORDS + "/product/Cafe";
    private static final String SUMMARY = ROOT + "sync-summary/crm";
    private static final String RETRY = ROOT + "crm/sync-retry/7";
    private static final TransactionScope A = scope("Tenant", "A");
    private static final Binding ORIGINAL = key(A, "WEB", "crm", "Cafe");
    private static final Sync FAILED = row(ORIGINAL, State.FAILED, 1, 4);
    private final CrmSyncRecordRepository legacy = mock(CrmSyncRecordRepository.class);
    private final CrmSyncGateway gateway = mock(CrmSyncGateway.class);
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private MockMvc mvc;

    private static TransactionScope scope(String tenant, String maison) {
        return TransactionScope.builder().tenantId(tenant).maisonId(maison).marketId("CN")
                .sellingEntityId("seller").build();
    }

    private static Binding key(TransactionScope scope, String channel, String vendor, String sku) {
        return new Binding(7, scope, channel, vendor, Type.PRODUCT_SYNC, "private-command", null, sku);
    }

    private static Access access(Operation operation) {
        return new Access("operator", A, Set.of("WEB"), "crm", operation);
    }

    private static Sync row(Binding key, State state, int count, long revision) {
        return new Sync(key, state, count, revision, null, null);
    }

    @BeforeEach void setup() {
        UserContext.set(UserContext.builder().userId("operator").roles(Set.of("sys_admin"))
                .activeTransactionScope(A).channelScope(Set.of("WEB")).build());
        var service = new CrmSyncService(beans.getBeanProvider(CrmSyncGateway.class));
        mvc = MockMvcBuilders.standaloneSetup(new CrmProxyController(null, null, null, null, legacy,
                null, null, null, null, null, service)).build();
    }

    @AfterEach void clear() {
        UserContext.clear();
        verifyNoInteractions(legacy);
    }

    @Test void noFallbackForUnboundOrAmbiguousIntegration() throws Exception {
        mvc.perform(get(RECORDS)).andExpect(status().isServiceUnavailable());
        mvc.perform(post(RETRY)).andExpect(status().isServiceUnavailable());
        beans.addBean("first", gateway);
        beans.addBean("second", mock(CrmSyncGateway.class));
        mvc.perform(get(SUMMARY)).andExpect(status().isServiceUnavailable());
        mvc.perform(get(PRODUCT)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(gateway);
    }

    @Test void badScopeRoleOrPageNeverReachesOwner() throws Exception {
        beans.addBean("integration", gateway);
        mvc.perform(get(RECORDS).param("page", "-1")).andExpect(status().isBadRequest());
        mvc.perform(get(RECORDS).param("size", "101")).andExpect(status().isBadRequest());
        UserContext.get().setChannelScope(Set.of("*"));
        mvc.perform(get(SUMMARY)).andExpect(status().isForbidden());
        UserContext.get().setChannelScope(Set.of("WEB"));
        UserContext.get().setRoles(Set.of("ops"));
        mvc.perform(post(RETRY)).andExpect(status().isForbidden());
        UserContext.get().setRoles(Set.of("sys_admin"));
        UserContext.get().setActiveTransactionScope(null);
        mvc.perform(get(RECORDS).header("X-Tenant", "Tenant")).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(post(RETRY)).andExpect(status().isUnauthorized());
        verifyNoInteractions(gateway);
    }

    @Test void rowsAndTotalAreBoundToTheSameAuthorizedQuery() throws Exception {
        beans.addBean("integration", gateway);
        var query = new Query(access(Operation.LIST), 1, 1);
        when(gateway.records(query)).thenReturn(new Page(query, List.of(FAILED), 3),
                new Page(new Query(access(Operation.LIST), 0, 1), List.of(FAILED), 3),
                new Page(query, List.of(FAILED), 1));
        mvc.perform(get(RECORDS + "?page=1&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3)).andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.data[0].status").value("FAILED"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-command"))));
        for (int i = 0; i < 2; i++) {
            mvc.perform(get(RECORDS + "?page=1&size=1")).andExpect(status().isServiceUnavailable());
        }
    }

    @Test void sameIdOtherOwnershipCannotBeListedOrRetried() throws Exception {
        beans.addBean("integration", gateway);
        var query = new Query(access(Operation.LIST), 0, 10);
        for (var key : List.of(key(scope("tenant", "A"), "WEB", "crm", "Cafe"),
                key(scope("Tenant", "B"), "WEB", "crm", "Cafe"), key(A, "POS", "crm", "Cafe"),
                key(A, "WEB", "other", "Cafe"))) {
            var foreign = row(key, State.FAILED, 1, 4);
            when(gateway.records(query)).thenReturn(new Page(query, List.of(foreign), 1));
            when(gateway.findForRetry(access(Operation.RETRY), 7)).thenReturn(Optional.of(foreign));
            mvc.perform(get(RECORDS)).andExpect(status().isNotFound());
            mvc.perform(post(RETRY)).andExpect(status().isNotFound());
        }
        verify(gateway, never()).enqueue(any());
    }

    @Test void historyAndSummaryRefuseMismatchedFacts() throws Exception {
        beans.addBean("integration", gateway);
        var history = access(Operation.PRODUCT_HISTORY);
        when(gateway.productHistory(history, "Cafe")).thenReturn(new ProductHistory(history, "Cafe", List.of(FAILED)),
                new ProductHistory(history, "Cafe", List.of(row(key(A, "WEB", "crm", "Café"), State.FAILED, 0, 0))));
        mvc.perform(get(PRODUCT)).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].sku").value("Cafe"));
        mvc.perform(get(PRODUCT)).andExpect(status().isNotFound());
        var access = access(Operation.SUMMARY);
        when(gateway.summary(access)).thenReturn(new Summary(access, 1, 0, 2, 0, 1, 1),
                new Summary(access(Operation.LIST), 0, 0, 0, 0, 0, 0),
                new Summary(access, Long.MAX_VALUE, 1, 0, 0, 0, 0));
        mvc.perform(get(SUMMARY)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(5));
        mvc.perform(get(SUMMARY)).andExpect(status().isServiceUnavailable());
        mvc.perform(get(SUMMARY)).andExpect(status().isServiceUnavailable());
    }

    @Test void retryRequiresCorrelatedNewRevisionAndNeverClaimsDelivery() throws Exception {
        beans.addBean("integration", gateway);
        var retry = new Retry(access(Operation.RETRY), FAILED);
        when(gateway.findForRetry(retry.access(), 7)).thenReturn(Optional.of(FAILED));
        when(gateway.enqueue(retry)).thenReturn(new Receipt(retry, row(ORIGINAL, State.RETRYING, 2, 5)),
                new Receipt(retry, row(ORIGINAL, State.SUCCESS, 2, 5)),
                new Receipt(retry, row(ORIGINAL, State.RETRYING, 2, 4)),
                new Receipt(retry, row(ORIGINAL, State.RETRYING, 1, 5)),
                new Receipt(retry, row(key(A, "WEB", "crm", "other"), State.RETRYING, 2, 5)),
                new Receipt(new Retry(access(Operation.LIST), FAILED), row(ORIGINAL, State.RETRYING, 2, 5)));
        mvc.perform(post(RETRY)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RETRYING"));
        for (int i = 0; i < 5; i++) mvc.perform(post(RETRY)).andExpect(status().isServiceUnavailable());
    }

    @Test void nonFailedRecordCannotBeEnqueued() throws Exception {
        beans.addBean("integration", gateway);
        for (State state : State.values()) {
            if (state == State.FAILED) continue;
            when(gateway.findForRetry(access(Operation.RETRY), 7)).thenReturn(Optional.of(row(ORIGINAL, state, 1, 4)));
            mvc.perform(post(RETRY)).andExpect(status().isConflict());
        }
        verify(gateway, never()).enqueue(any());
    }
}
