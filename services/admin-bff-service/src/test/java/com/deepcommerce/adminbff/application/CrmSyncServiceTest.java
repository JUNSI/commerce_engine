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
        mvc = MockMvcBuilders.standaloneSetup(new CrmProxyController(legacy, Optional.empty(), null, service)).build();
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

    private static final String CRM = ROOT + "crm/";
    private static final String TAGS = "contacts/c1/tags";

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder send(
            String path, String body) {
        return post(CRM + path).contentType("application/json").content(body);
    }

    private static Plan plan(Intent intent) {
        return new Plan(intent, "WEB", "private-command", 9);
    }

    @Test void noInitialDispatchWithoutOneOwnerAndCompleteVerifiedScope() throws Exception {
        var request = send("sync-contact", "{\"customerId\":\"c1\"}");
        mvc.perform(request).andExpect(status().isServiceUnavailable());
        beans.addBean("integration", gateway);
        UserContext.get().setRoles(Set.of("ops"));
        mvc.perform(request).andExpect(status().isForbidden());
        UserContext.get().setRoles(Set.of("sys_admin"));
        UserContext.get().setActiveTransactionScope(null);
        mvc.perform(request).andExpect(status().isForbidden());
        mvc.perform(get(CRM + TAGS)).andExpect(status().isForbidden());
        UserContext.clear();
        mvc.perform(request).andExpect(status().isUnauthorized());
        verifyNoInteractions(gateway);
    }

    @Test void rejectsArbitraryPayloadsAndMalformedOrDuplicateTargetsBeforeResolution() throws Exception {
        beans.addBean("integration", gateway);
        for (var request : List.of(
                send("sync-contact", "{\"customerId\":\"c1\",\"profile\":{}}"),
                send("sync-product", "{\"sku\":\"s\",\"tenant\":\"B\"}"),
                send("track-event", "{\"customerId\":\"c1\",\"eventType\":\"*\"}"),
                send(TAGS, "{\"tags\":[1]}"), send(TAGS, "{\"tags\":[]}"),
                send("campaigns/x/send", "{\"customerIds\":[\"a\",\"a\"]}"),
                send("campaigns/x/send", "{\"customerIds\":[\"a\",\" b\"]}"))) {
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(gateway);
    }

    @Test void refusesChangedRecipientsScopeChannelAndRevisionBeforeSubmission() throws Exception {
        beans.addBean("integration", gateway);
        var intent = new Intent(access(Operation.CAMPAIGN), null, null, "x", null, List.of(), List.of("a", "b"));
        var other = new Access("operator", scope("Tenant", "B"), Set.of("WEB"), "crm", Operation.CAMPAIGN);
        when(gateway.resolve(intent)).thenReturn(Optional.empty())
                .thenReturn(Optional.of(plan(new Intent(intent.access(), null, null, "x", null,
                        List.of(), List.of("a")))))
                .thenReturn(Optional.of(plan(new Intent(other, null, null, "x", null, List.of(), intent.recipients()))))
                .thenReturn(Optional.of(new Plan(intent, "STORE", "cmd", 2)))
                .thenReturn(Optional.of(new Plan(intent, "WEB", "cmd", -1)));
        var request = send("campaigns/x/send", "{\"customerIds\":[\"a\",\"b\"]}");
        for (int i = 0; i < 4; i++) mvc.perform(request).andExpect(status().isNotFound());
        mvc.perform(request).andExpect(status().isServiceUnavailable());
        verify(gateway, never()).submit(any());
    }

    @Test void approvedReferencesOnlyAndAcceptanceIsNeverDelivery() throws Exception {
        beans.addBean("integration", gateway);
        when(gateway.resolve(any())).thenAnswer(call -> Optional.of(plan(call.getArgument(0))));
        when(gateway.submit(any())).thenAnswer(call -> {
            Plan plan = call.getArgument(0);
            var i = plan.intent();
            Type type = switch (i.access().operation()) {
                case CONTACT -> Type.CONTACT_SYNC;
                case PRODUCT -> Type.PRODUCT_SYNC;
                case EVENT -> Type.EVENT_SYNC;
                case CAMPAIGN -> Type.CAMPAIGN_SEND;
                case ADD_TAGS, REMOVE_TAGS -> Type.TAG_SYNC;
                default -> throw new AssertionError();
            };
            var binding = new Binding(7, A, "WEB", "crm", type, plan.commandId(), i.customerId(), i.sku());
            return new Submission(plan, row(binding, State.PENDING, 0, 1));
        });
        for (var request : List.of(send("sync-contact", "{\"customerId\":\"c1\"}"),
                send("sync-product", "{\"sku\":\"Cafe\",\"name\":\"private\"}"),
                send("track-event", "{\"customerId\":\"c1\",\"eventType\":\"visit\"}"),
                send(TAGS, "{\"tags\":[\"vip\"]}"), send(TAGS + "/remove", "{\"tags\":[\"vip\"]}"),
                send("campaigns/x/send", "{\"customerIds\":[\"a\",\"b\"]}"))) {
            mvc.perform(request).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("PENDING"))
                    .andExpect(jsonPath("$.data.syncRecordId").value(7))
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private"))));
        }
        verify(gateway).submit(plan(new Intent(access(Operation.PRODUCT), null, "Cafe", null, null, List.of(), List.of())));
        for (var op : List.of(Operation.ADD_TAGS, Operation.REMOVE_TAGS)) {
            verify(gateway).submit(plan(new Intent(access(op), "c1", null, null, null, List.of("vip"), List.of())));
        }
    }

    @Test void refusesWrongProductPrematureSuccessOrStaleReceipt() throws Exception {
        beans.addBean("integration", gateway);
        var intent = new Intent(access(Operation.PRODUCT), null, "Cafe", null, null, List.of(), List.of());
        var plan = plan(intent);
        when(gateway.resolve(intent)).thenReturn(Optional.of(plan));
        when(gateway.submit(plan)).thenReturn(
                new Submission(plan, row(key(A, "WEB", "crm", "Café"), State.PENDING, 0, 1)),
                new Submission(plan, row(ORIGINAL, State.SUCCESS, 0, 1)),
                new Submission(new Plan(intent, "WEB", plan.commandId(), 8), row(ORIGINAL, State.PENDING, 0, 1)));
        for (int i = 0; i < 3; i++) {
            mvc.perform(send("sync-product", "{\"sku\":\"Cafe\"}")).andExpect(status().isServiceUnavailable());
        }
    }

    @Test void tagReadRequiresAnExactCorrelatedSnapshotAndNeverEnqueues() throws Exception {
        beans.addBean("integration", gateway);
        var intent = new Intent(access(Operation.READ_TAGS), "c1", null, null, null, List.of(), List.of());
        var plan = plan(intent);
        when(gateway.resolve(intent)).thenReturn(Optional.of(plan));
        when(gateway.readTags(plan)).thenReturn(new Tags(new Plan(intent, "WEB", "other", 9), List.of("hidden")),
                new Tags(plan, List.of("*")), new Tags(plan, List.of("vip")));
        mvc.perform(get(CRM + TAGS)).andExpect(status().isServiceUnavailable());
        mvc.perform(get(CRM + TAGS)).andExpect(status().isServiceUnavailable());
        mvc.perform(get(CRM + TAGS)).andExpect(status().isOk()).andExpect(jsonPath("$.data.tags[0]").value("vip"));
        verify(gateway, never()).submit(any());
    }
}
