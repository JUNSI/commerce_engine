package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.adapter.web.AdapterProxyController;
import com.deepcommerce.adminbff.application.OmsSyncGateway.*;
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

class OmsSyncServiceTest {
    private static final String ROOT = "/admin/api/v1/adapters/";
    private static final String RETRY = ROOT + "oms/sync-retry/7";
    private static final TransactionScope A = scope("T", "A", "CN", "seller");
    private static final TransactionScope B = scope("T", "B", "CN", "seller");
    private static final Access ACCESS = new Access("operator", A, Set.of("WEB"), "oms");
    private static final Order ORDER = order(A);
    private static final Sync RECORD = failed(ORDER);
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();
    private final OmsSyncGateway gateway = mock(OmsSyncGateway.class);
    private MockMvc mvc;

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        return TransactionScope.builder().tenantId(tenant).maisonId(maison).marketId(market).sellingEntityId(seller).build();
    }

    private static Order order(TransactionScope scope) {
        return new Order(scope, "oms", "WEB", 42, "SAME", 3, "PAID");
    }

    private static Sync failed(Order order) { return new Sync(7, order, Type.ORDER_PUSH, State.FAILED, 0, 1); }

    private static void login(TransactionScope scope) {
        UserContext.set(UserContext.builder().userId("operator").activeTransactionScope(scope)
                .roles(Set.of("sys_admin")).channelScope(Set.of("WEB")).build());
    }

    @BeforeEach void setup() {
        login(A);
        var service = new OmsSyncService(beans.getBeanProvider(OmsSyncGateway.class));
        mvc = MockMvcBuilders.standaloneSetup(new AdapterProxyController(null, null, null, java.util.Optional.empty(),
                null, null, null, service, null, null, null, null, null, null)).build();
    }

    @AfterEach void clear() { UserContext.clear(); }

    @Test void missingIdentityScopeOrGrantCannotEvenReadAndMultipleOwnersFailClosed() throws Exception {
        mvc.perform(post(RETRY)).andExpect(status().isServiceUnavailable());
        beans.addBean("integration", gateway);
        login(null);
        mvc.perform(post(RETRY).header("X-CE-Tenant-Id", "T")).andExpect(status().isForbidden());
        login(A);
        UserContext.get().setChannelScope(Set.of());
        mvc.perform(post(RETRY)).andExpect(status().isForbidden());
        login(A);
        UserContext.get().setRoles(Set.of("ops"));
        mvc.perform(post(RETRY)).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(post(RETRY)).andExpect(status().isUnauthorized());
        login(A);
        beans.addBean("conflicting", mock(OmsSyncGateway.class));
        mvc.perform(post(RETRY)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(gateway);
    }

    @Test void mismatchedRecordIsHiddenBeforeOrderLookupOrDispatch() throws Exception {
        beans.addBean("integration", gateway);
        for (var other : List.of(order(B), order(scope("t","A","CN","seller")),
                order(scope("T","A","FR","seller")), order(scope("T","A","CN","other")),
                new Order(A,"other","WEB",42,"SAME",3,"PAID"),
                new Order(A,"oms","POS",42,"SAME",3,"PAID"),
                new Order(null,"oms","WEB",42,"SAME",3,"PAID"))) {
            when(gateway.record(ACCESS, 7)).thenReturn(Optional.of(failed(other)));
            mvc.perform(post(RETRY)).andExpect(status().isNotFound());
        }
        verify(gateway, never()).order(any(), any());
        verify(gateway, never()).submit(any());
    }

    @Test void sameNumberCannotSubstituteChangedOrderOrRevisionAndOnlyFailedPushCanRetry() throws Exception {
        beans.addBean("integration", gateway);
        when(gateway.record(ACCESS, 7)).thenReturn(Optional.of(RECORD));
        for (var other : List.of(order(B), new Order(A,"oms","WEB",43,"SAME",3,"PAID"),
                new Order(A,"oms","WEB",42,"SAME",4,"PAID"))) {
            when(gateway.order(ACCESS, "SAME")).thenReturn(Optional.of(other));
            mvc.perform(post(RETRY)).andExpect(status().isNotFound());
        }
        when(gateway.record(ACCESS, 7)).thenReturn(Optional.of(new Sync(7, ORDER, Type.ORDER_PUSH, State.SUCCESS, 0, 1)));
        mvc.perform(post(RETRY)).andExpect(status().isConflict());
        verify(gateway, never()).submit(any());
    }

    @Test void exactRetryUsesOneBoundCommandAndNeverInventsSuccess() throws Exception {
        beans.addBean("integration", gateway);
        when(gateway.record(ACCESS, 7)).thenReturn(Optional.of(RECORD));
        when(gateway.order(ACCESS, "SAME")).thenReturn(Optional.of(ORDER));
        var command = new Command(ACCESS, Action.RETRY, ORDER, RECORD);
        when(gateway.submit(command)).thenReturn(new Receipt(command,
                new Sync(7, ORDER, Type.ORDER_PUSH, State.RETRYING, 1, 2)));
        mvc.perform(post(RETRY)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RETRYING"))
                .andExpect(jsonPath("$.data.retryCount").value(1));
        verify(gateway).submit(command);
    }

    @Test void forgedManualOutcomeAndForeignHandoffCancelOrEnqueueNeverDispatch() throws Exception {
        beans.addBean("integration", gateway);
        for (var path : List.of("sync-records", "sync-trigger", "handoff", "cancel")) {
            mvc.perform(post(ROOT + "oms/" + path).contentType("application/json")
                    .content("{\"orderNo\":\"SAME\",\"status\":\"SUCCESS\"}")).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(gateway);
        when(gateway.order(ACCESS, "SAME")).thenReturn(Optional.of(order(B)));
        for (var path : List.of("sync-records", "sync-trigger", "handoff", "cancel")) {
            mvc.perform(post(ROOT + "oms/" + path).contentType("application/json")
                    .content("{\"orderNo\":\"SAME\"}")).andExpect(status().isNotFound());
        }
        verify(gateway, never()).submit(any());
    }

    @Test void listTotalsAndReconciliationAreBoundBeforePagingAndRejectMixedResults() throws Exception {
        beans.addBean("integration", gateway);
        var other = new Access("operator", B, Set.of("WEB"), "oms");
        when(gateway.records(ACCESS, 0, 10)).thenReturn(new Page(ACCESS, List.of(RECORD), 1),
                new Page(ACCESS, List.of(RECORD, failed(order(B))), 2));
        when(gateway.summary(ACCESS)).thenReturn(new Summary(ACCESS, 0, 0, 1, 0, 0),
                new Summary(other, 0, 0, 2, 0, 0));
        when(gateway.reconcile(ACCESS, 0, 100)).thenReturn(List.of(new Discrepancy(ORDER, failed(order(B)))));
        mvc.perform(get(ROOT + "oms/sync-records")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(ROOT + "oms/sync-records")).andExpect(status().isNotFound());
        mvc.perform(get(ROOT + "sync-summary/oms")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(ROOT + "sync-summary/oms")).andExpect(status().isServiceUnavailable());
        mvc.perform(get(ROOT + "oms/reconcile")).andExpect(status().isNotFound());
        verify(gateway, never()).submit(any());
    }
}
