package com.deepcommerce.adminbff.infrastructure.security;

import com.deepcommerce.adminbff.application.CrmSyncGateway;
import com.deepcommerce.adminbff.application.CrmSyncService;
import com.deepcommerce.adminbff.adapter.web.CrmProxyController;
import com.deepcommerce.adminbff.adapter.web.AdapterProxyController;
import com.deepcommerce.adminbff.application.OmsSyncGateway;
import com.deepcommerce.adminbff.application.OmsSyncService;
import com.deepcommerce.adminbff.adapter.web.ReviewModeController;
import com.deepcommerce.adminbff.domain.adapter.AdapterInterfaceRepository;
import com.deepcommerce.adminbff.domain.adapter.AdapterRepository;
import com.deepcommerce.adminbff.domain.adapter.CallLogRepository;
import com.deepcommerce.adminbff.domain.adapter.CrmSegmentRepository;
import com.deepcommerce.adminbff.domain.adapter.CrmSyncRecordRepository;
import com.deepcommerce.adminbff.domain.adapter.FieldMappingRepository;
import com.deepcommerce.adminbff.domain.adapter.FieldMappingTransformer;
import com.deepcommerce.adminbff.infrastructure.config.WebMvcConfig;
import com.deepcommerce.adminbff.infrastructure.web.ResponseStatusExceptionHandler;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class VerifiedAdminRequestTest {
    private static final String AUTHORIZATION = "Bearer identity-fixture";
    private static final String ACTIVE = """
            {"active":true,"sub":"verified-operator","roles":["security"],
             "store_scope":["approved-store"],"channel_scope":[],"brand_scope":[]}
            """;
    private final CrmSyncGateway crm =
            mock(CrmSyncGateway.class);
    private final CrmSyncRecordRepository syncRecords = mock(CrmSyncRecordRepository.class);
    private final OmsSyncGateway oms = mock(OmsSyncGateway.class);
    private HttpServer verifier;
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private String endpoint;
    private final AtomicInteger verificationCalls = new AtomicInteger();
    private volatile int verifierStatus;
    private volatile String verifierBody;

    @BeforeEach
    void start() throws Exception {
        verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        verifierStatus = 200;
        verifierBody = ACTIVE;
        verifier.createContext("/auth/verify", exchange -> {
            verificationCalls.incrementAndGet();
            byte[] body = verifierBody.getBytes(StandardCharsets.UTF_8);
            if (!"POST".equals(exchange.getRequestMethod())
                    || !AUTHORIZATION.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(400, -1);
            } else {
                exchange.sendResponseHeaders(verifierStatus, body.length);
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        verifier.start();
        endpoint = "http://127.0.0.1:" + verifier.getAddress().getPort() + "/auth/verify";
        var environment = new MockEnvironment().withProperty("ce.identity.admin-verifier-url", endpoint);
        environment.setActiveProfiles("test");

        var reviewMode = mock(ReviewModeService.class);
        when(reviewMode.getStatus(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(new ReviewModeService.ReviewModeStatus(false, null, null));
        context = new AnnotationConfigWebApplicationContext();
        context.setEnvironment(environment);
        context.setServletContext(new MockServletContext());
        context.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("reviewModeService", reviewMode);
            factory.registerSingleton("objectMapper", new ObjectMapper());
            factory.registerSingleton("syncRecords", syncRecords);
            factory.registerSingleton("oms", oms);
            factory.registerSingleton("crm", crm);
            var sync = new OmsSyncService(factory.getBeanProvider(OmsSyncGateway.class));
            factory.registerSingleton("adapterProxy", new AdapterProxyController(null, null, null, java.util.Optional.empty(),
                    null, null, null, sync, null, null, null, null, null, null));
            for (Class<?> dependency : java.util.List.of(AdapterRepository.class, FieldMappingRepository.class,
                    CallLogRepository.class, CrmSegmentRepository.class, AdapterInterfaceRepository.class,
                    FieldMappingTransformer.class)) {
                factory.registerSingleton(dependency.getName(), mock(dependency));
            }
        });
        context.register(WebFixture.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void stop() {
        if (context != null) context.close();
        if (verifier != null) verifier.stop(0);
        assertNull(UserContext.get());
    }

    @Test
    void omsRetryOnReusedThreadCannotBorrowScopeFromHeadersOrThePreviousSession() throws Exception {
        String path = "/admin/api/v1/adapters/oms/sync-retry/7";
        String verified = """
                {"active":true,"sub":"verified-operator","roles":["sys_admin"],"store_scope":[],
                 "channel_scope":["WEB"],"brand_scope":[],"active_transaction_scope":
                 {"tenant":"T","maison":"%s","market":"CN","seller":"seller"}}
                """;
        var seen = new java.util.ArrayList<String>();
        when(oms.record(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(7L))).thenAnswer(call -> {
            OmsSyncGateway.Access access = call.getArgument(0);
            seen.add(access.scope().getMaisonId());
            assertEquals("verified-operator", access.subject());
            return java.util.Optional.empty();
        });
        for (String maison : java.util.List.of("A", "B", "anonymous", "A")) {
            verifierBody = verified.formatted(maison);
            var request = post(path).header("X-CE-Maison-Id", "A").header("X-Roles", "sys_admin");
            if ("anonymous".equals(maison)) {
                mvc.perform(request).andExpect(status().isUnauthorized());
            } else {
                mvc.perform(request.header("Authorization", AUTHORIZATION)).andExpect(status().isNotFound());
            }
            assertNull(UserContext.get());
        }
        assertEquals(java.util.List.of("A", "B", "A"), seen);
        assertEquals(3, verificationCalls.get());
        org.mockito.Mockito.verify(oms, org.mockito.Mockito.never()).submit(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void crmRetryOnReusedThreadCannotBorrowScopeFromHeadersOrThePreviousSession() throws Exception {
        String path = "/admin/api/v1/crm/fixture/sync-retry/7";
        String verified = """
                {"active":true,"sub":"verified-operator","roles":["sys_admin"],"store_scope":[],
                 "channel_scope":["WEB"],"brand_scope":[],"active_transaction_scope":
                 {"tenant":"T","maison":"%s","market":"CN","seller":"seller"}}
                """;
        var seen = new java.util.ArrayList<String>();
        when(crm.findForRetry(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(7L))).thenAnswer(call -> {
            CrmSyncGateway.Access access = call.getArgument(0);
            seen.add(access.scope().getMaisonId());
            assertEquals("verified-operator", access.subject());
            return java.util.Optional.empty();
        });
        for (String maison : java.util.List.of("A", "B", "anonymous", "A")) {
            verifierBody = verified.formatted(maison);
            var request = post(path).header("X-CE-Maison-Id", "A").header("X-Roles", "sys_admin");
            if ("anonymous".equals(maison)) {
                mvc.perform(request).andExpect(status().isUnauthorized());
            } else {
                mvc.perform(request.header("Authorization", AUTHORIZATION)).andExpect(status().isNotFound());
            }
            assertNull(UserContext.get());
        }
        assertEquals(java.util.List.of("A", "B", "A"), seen);
        assertEquals(3, verificationCalls.get());
        org.mockito.Mockito.verifyNoInteractions(syncRecords);
        org.mockito.Mockito.verify(crm, org.mockito.Mockito.never()).enqueue(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void crmSubmissionOnReusedThreadCannotBorrowScopeFromHeadersOrThePreviousSession() throws Exception {
        String path = "/admin/api/v1/crm/fixture/sync-contact";
        String verified = """
                {"active":true,"sub":"verified-operator","roles":["sys_admin"],"store_scope":[],
                 "channel_scope":["WEB"],"brand_scope":[],"active_transaction_scope":
                 {"tenant":"T","maison":"%s","market":"CN","seller":"seller"}}
                """;
        var seen = new java.util.ArrayList<String>();
        when(crm.resolve(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            CrmSyncGateway.Intent intent = call.getArgument(0);
            var access = intent.access();
            assertEquals(CrmSyncGateway.Operation.CONTACT, access.operation());
            seen.add(access.scope().getMaisonId());
            assertEquals("verified-operator", access.subject());
            return java.util.Optional.empty();
        });
        for (String maison : java.util.List.of("A", "B", "anonymous", "A")) {
            verifierBody = verified.formatted(maison);
            var request = post(path).contentType("application/json").content("{\"customerId\":\"same\"}")
                    .header("X-CE-Maison-Id", "A").header("X-Roles", "sys_admin");
            if ("anonymous".equals(maison)) {
                mvc.perform(request).andExpect(status().isUnauthorized());
            } else {
                mvc.perform(request.header("Authorization", AUTHORIZATION)).andExpect(status().isNotFound());
            }
            assertNull(UserContext.get());
        }
        assertEquals(java.util.List.of("A", "B", "A"), seen);
        assertEquals(3, verificationCalls.get());
        org.mockito.Mockito.verifyNoInteractions(syncRecords);
        org.mockito.Mockito.verify(crm, org.mockito.Mockito.never()).submit(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void unverifiedIdentityHeadersDoNotSupplyAnActor() throws Exception {
        mvc.perform(get("/admin/api/v1/fixture").header("X-User-Id", "unverified")
                        .header("X-Roles", "sys_admin"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, verificationCalls.get());
    }

    @Test
    void verifiedActorAndScopeWinOverRequestHeaders() throws Exception {
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION)
                        .header("X-User-Id", "unverified").header("X-Store-Scope", "other-store")
                        .header("X-Roles", "sys_admin").header("X-Review-Mode", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string("verified-operator/approved-store/false/false"));
        assertEquals(1, verificationCalls.get());
        assertNull(UserContext.get());
    }

    @Test
    void reusedRequestThreadCannotCarryPriorStoreScopeAcrossRequests() throws Exception {
        var worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                        .andExpect(status().isOk())
                        .andExpect(content().string("verified-operator/approved-store/false/false"));
                assertNull(UserContext.get());

                verifierBody = ACTIVE.replace("verified-operator", "second-operator")
                        .replace("approved-store", "other-approved-store");
                mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                        .andExpect(status().isOk())
                        .andExpect(content().string("second-operator/other-approved-store/false/false"));
                assertNull(UserContext.get());

                mvc.perform(get("/admin/api/v1/fixture").header("X-Store-Scope", "approved-store"))
                        .andExpect(status().isUnauthorized());
                assertNull(UserContext.get());
                verifierBody = ACTIVE;
                mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                        .andExpect(status().isOk())
                        .andExpect(content().string("verified-operator/approved-store/false/false"));
                assertNull(UserContext.get());
                return null;
            }).get(10, TimeUnit.SECONDS);
            assertEquals(3, verificationCalls.get());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void asynchronousHandoffAndFailedReauthenticationBothClearTheWorker() {
        var auth = context.getBean(AuthInterceptor.class);
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        request.addHeader("Authorization", AUTHORIZATION);
        assertTrue(auth.preHandle(request, response, this));
        assertEquals("verified-operator", UserContext.get().getUserId());
        auth.afterConcurrentHandlingStarted(request, response, this);
        assertNull(UserContext.get());

        assertTrue(auth.preHandle(request, response, this));
        request.removeHeader("Authorization");
        var rejection = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> auth.preHandle(request, response, this));
        assertEquals(401, rejection.getStatusCode().value());
        assertNull(UserContext.get());
    }

    @Test
    void verifiedCallerStillNeedsPermission() throws Exception {
        mvc.perform(get("/admin/api/v1/permission-fixture").header("Authorization", AUTHORIZATION)
                        .header("X-Roles", "sys_admin").header("X-Review-Mode", "true"))
                .andExpect(status().isForbidden());
    }

    @Test
    void wildcardRoleCannotReachMissingOrBlankPermissionDeclarations() throws Exception {
        verifierBody = ACTIVE.replace("\"security\"", "\"sys_admin\"");
        mvc.perform(get("/admin/api/v1/unclassified").header("Authorization", AUTHORIZATION))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/api/v1/blank-permission").header("Authorization", AUTHORIZATION))
                .andExpect(status().isForbidden());
    }

    @Test
    void unclassifiedCrmWebhookCannotPersistEvenForVerifiedWildcardRole() throws Exception {
        verifierBody = ACTIVE.replace("\"security\"", "\"sys_admin\"");
        mvc.perform(post("/admin/api/v1/crm/webhook/fixture")
                        .header("Authorization", AUTHORIZATION)
                        .contentType("application/json")
                        .content("{\"eventType\":\"fixture\"}"))
                .andExpect(handler().handlerType(CrmProxyController.class))
                .andExpect(handler().methodName("receiveWebhook"))
                .andExpect(status().isForbidden());
        assertEquals(1, verificationCalls.get());
        verifyNoInteractions(syncRecords);
        assertNull(UserContext.get());
    }

    @Test
    void reviewModeStatusRemainsAvailableToItsSecurityRole() throws Exception {
        mvc.perform(get("/admin/api/v1/review-mode/status").header("Authorization", AUTHORIZATION))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
        mvc.perform(get("/admin/api/v1/review-mode/status").param("userId", "second-operator")
                        .header("Authorization", AUTHORIZATION))
                .andExpect(status().isForbidden());
        verifierBody = ACTIVE.replace("\"security\"", "\"ops\"");
        mvc.perform(get("/admin/api/v1/review-mode/status").header("Authorization", AUTHORIZATION))
                .andExpect(status().isForbidden());
    }

    @Test
    void unavailableVerifierRemainsDistinctFromInvalidIdentity() throws Exception {
        verifierStatus = 401;
        verifierBody = "{\"active\":false,\"error\":\"INVALID_SIGNATURE\"}";
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isUnauthorized());

        verifierBody = "{\"active\":false,\"error\":\"INVALID_SCOPE_CLAIM\"}";
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isUnauthorized());

        verifierBody = "{\"active\":false,\"error\":\"IDENTITY_UNAVAILABLE\"}";
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void ambiguousCredentialsNeverReachTheVerifier() throws Exception {
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION, AUTHORIZATION))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION + ", " + AUTHORIZATION))
                .andExpect(status().isUnauthorized());
        assertEquals(0, verificationCalls.get());
    }

    @Test
    void ambiguousVerifierDocumentsCannotSupplyPrivileges() throws Exception {
        verifierBody = ACTIVE.replace("\"roles\":", "\"roles\":[\"sys_admin\"],\"roles\":");
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isServiceUnavailable());
        verifierBody = ACTIVE + "{}";
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void malformedActiveResponseFailsClosed() throws Exception {
        verifierBody = "{\"active\":true,\"sub\":\"fixture\",\"roles\":\"sys_admin\"}";
        mvc.perform(get("/admin/api/v1/fixture").header("Authorization", AUTHORIZATION))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void plainHttpVerifierIsRestrictedToTheIsolatedTestProfile() {
        var environment = new MockEnvironment();
        assertThrows(IllegalArgumentException.class,
                () -> new VerifiedAdminIdentityClient(endpoint, environment, new ObjectMapper()));
        environment.setActiveProfiles("test", "production");
        assertThrows(IllegalArgumentException.class,
                () -> new VerifiedAdminIdentityClient(endpoint, environment, new ObjectMapper()));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({WebMvcConfig.class, AuthInterceptor.class, VerifiedAdminIdentityClient.class,
            PermissionInterceptor.class, PermissionExceptionHandler.class,
            ResponseStatusExceptionHandler.class, FixtureController.class, ReviewModeController.class,
            CrmProxyController.class, CrmSyncService.class,
            com.deepcommerce.adminbff.application.AdapterDiagnostics.class})
    static class WebFixture {
    }

    @RestController
    static class FixtureController {
        @GetMapping("/admin/api/v1/fixture")
        @RequirePermission("sc:user:view")
        String identity() {
            var caller = UserContext.get();
            return caller.getUserId() + "/" + String.join(",", caller.getStoreScope())
                    + "/" + caller.hasRole("sys_admin") + "/" + caller.isReviewMode();
        }

        @GetMapping("/admin/api/v1/permission-fixture")
        @RequirePermission("fixture:permission")
        String protectedResource() {
            return "protected";
        }

        @GetMapping("/admin/api/v1/unclassified")
        String unclassified() {
            throw new AssertionError("Unclassified protected handler was invoked");
        }

        @GetMapping("/admin/api/v1/blank-permission")
        @RequirePermission("")
        String blankPermission() {
            throw new AssertionError("Blank-permission protected handler was invoked");
        }
    }
}
