package com.deepcommerce.apps.integration.connector;

import com.deepcommerce.adapterframework.audit.domain.repository.MessageAuditRepository;
import com.deepcommerce.platform.security.permission.RequirePermission;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = com.deepcommerce.apps.integration.IntegrationRuntimeApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration-api")
@TestPropertySource(properties = {
    "spring.config.name=integration-runtime",
    "spring.datasource.url=jdbc:h2:mem:integration_governance_test;DB_CLOSE_DELAY=-1;MODE=MySQL",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.rabbitmq.listener.simple.auto-startup=false",
    "spring.rabbitmq.listener.direct.auto-startup=false",
    "spring.cloud.consul.enabled=false",
    "spring.cloud.consul.discovery.enabled=false",
    "ce.synthetic.enabled=false",
    "ce.integration.simulator.allowed=true",
    "ce.integration.health-probe.enabled=true",
    "ce.integration.config-apply.enabled=true",
    "ce.integration.callback.secret=test-callback-secret",
    "ce.internal.service-token=test-internal-token",
    "ce.integration.auth.mode=jwt",
    "ce.integration.auth.hmac-secret=test-integration-hmac-secret-32-bytes!!",
    "ce.integration.auth.issuer=ce-test",
    "ce.integration.auth.audience=integration-api",
    "ce.integration.auth.require-mfa=false",
    "ce.ownership.mode=observe"
})
class IntegrationGovernanceControllerIntegrationTest {

    private static final String HMAC_SECRET = "test-integration-hmac-secret-32-bytes!!";

    @MockBean(name = "integrationTopology")
    private RabbitAdmin integrationTopology;

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ConnectorRepository connectorRepository;
    @Autowired ConnectorInstanceRepository instanceRepository;
    @Autowired MaisonConnectorBindingRepository bindingRepository;
    @Autowired OmsConnectorAuthorizationRepository authorizationRepository;
    @Autowired OmsSwitchHistoryRepository switchHistoryRepository;
    @Autowired MessageAuditRepository messageAuditRepository;
    @Autowired InventorySellableProjectionRepository projectionRepository;
    @Autowired ConnectorHealthCheckRepository healthCheckRepository;
    @Autowired ConnectorOperationEventRepository operationEventRepository;
    @Autowired IntegrationAuditEventRepository auditEventRepository;

    @BeforeEach
    void seedData() {
        projectionRepository.deleteAll();
        healthCheckRepository.deleteAll();
        operationEventRepository.deleteAll();
        auditEventRepository.deleteAll();
        switchHistoryRepository.deleteAll();
        messageAuditRepository.deleteAll();
        authorizationRepository.deleteAll();
        bindingRepository.deleteAll();
        instanceRepository.deleteAll();
        connectorRepository.deleteAll();

        seedConnector("oms-baison", "OMS-Baison", "oms", "2.1.0", "healthy", true, "INTEGRATION");
        seedConnector("oms-baozun", "OMS-Baozun", "oms", "1.8.3", "healthy", true, "INTEGRATION");
        seedConnector("oms-baison-canary", "OMS-Baison Canary", "oms", "2.2.0", "healthy", true, "INTEGRATION");
        seedConnector("payment-alipay", "Alipay", "payment", "3.0.1", "healthy", true, "PAYMENT");

        seedBinding("maison-a", "maison-a", "oms-baison");
        seedBinding("maison-b", "maison-b", "oms-baozun");
        seedAuthorization("maison-a", "maison-a", "oms-baison-canary", "ADMIN");
    }

    private void seedConnector(String id, String name, String type, String version, String status,
                               boolean simulated, String owner) {
        Connector connector = new Connector();
        connector.setId(id);
        connector.setName(name);
        connector.setType(type);
        connector.setVersion(version);
        connector.setStatus(status);
        connector.setSimulated(simulated);
        connector.setOwner(owner);
        connectorRepository.save(connector);
        ConnectorInstance instance = new ConnectorInstance();
        instance.setId(id + "-nonprod");
        instance.setConnectorId(id);
        instance.setEnvironment("non-prod");
        instance.setEndpoint("sim://" + id);
        instance.setStatus(status);
        instance.setVersion(version);
        instance.setSimulated(simulated);
        instanceRepository.save(instance);
    }

    private void seedBinding(String tenantId, String maisonId, String connectorId) {
        MaisonConnectorBinding binding = new MaisonConnectorBinding();
        binding.setTenantId(tenantId);
        binding.setMaisonId(maisonId);
        binding.setConnectorType("oms");
        binding.setConnectorId(connectorId);
        binding.setInstanceId(connectorId + "-nonprod");
        binding.setAuthorized(true);
        bindingRepository.save(binding);
    }

    private void seedAuthorization(String tenantId, String maisonId, String connectorId, String source) {
        OmsConnectorAuthorization authorization = new OmsConnectorAuthorization();
        authorization.setTenantId(tenantId);
        authorization.setMaisonId(maisonId);
        authorization.setConnectorId(connectorId);
        authorization.setAuthorized(true);
        authorization.setAuthorizationSource(source);
        authorizationRepository.save(authorization);
    }

    private String token(String subject, String username, String... roles) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
            .subject(subject)
            .issuer("ce-test")
            .audience("integration-api")
            .claim("preferred_username", username)
            .claim("roles", List.of(roles))
            .claim("realm_access", Map.of("roles", List.of(roles)))
            .claim("tenant", "maison-a")
            .claim("kind", "SERVICE")
            .claim("acr", "mfa")
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(600)))
            .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(HMAC_SECRET.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private String integratorToken() throws Exception {
        return token("u-integrator", "integrator-user", "integrator");
    }

    private String auditorToken() throws Exception {
        return token("u-auditor", "auditor-user", "auditor");
    }

    @Test
    void controllerEndpointsDeclareRequirePermission() throws Exception {
        assertPermission("landscape", "ic:adapter:view");
        assertPermission("effectiveOms", "ic:adapter:view");
        assertPermission("effectiveAdapter", "ic:adapter:view");
        assertPermission("adapterInterfaceCatalog", "ic:adapter:view|dp:api:view");
        assertPermission("capabilities", "ic:adapter:view");
        assertPermission("probeConnector", "ic:adapter:probe");
        assertPermission("probeAll", "ic:adapter:probe");
        assertPermission("healthChecks", "ic:adapter:view");
        assertPermission("operations", "ic:adapter:view");
        assertPermission("switchOms", "ic:adapter:switch");
        assertPermission("omsSwitchHistory", "ic:adapter:view");
        assertPermission("omsSwitchHistoryPage", "ic:adapter:view");
        assertPermission("exportOmsSwitchHistory", "ic:adapter:view");
        assertPermission("cachedSellable", "ic:adapter:view");
        assertPermission("availability", "ic:adapter:availability");
        assertPermission("validateConnectorConfig", "ic:adapter:config");
        assertPermission("applyConnectorConfig", "ic:adapter:config");
    }

    private void assertPermission(String methodName, String expected) throws Exception {
        Method method = java.util.Arrays.stream(IntegrationGovernanceController.class.getDeclaredMethods())
            .filter(m -> m.getName().equals(methodName))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing controller method " + methodName));
        RequirePermission annotation = method.getAnnotation(RequirePermission.class);
        assertNotNull(annotation, "Missing @RequirePermission on " + methodName);
        assertEquals(expected, annotation.value());
    }

    @Test
    void unauthenticatedAndReadOnlyRolesAreRejectedByPermissionInterceptor() throws Exception {
        mockMvc.perform(get("/api/v1/integrations/landscape")
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/v1/integrations/landscape")
                .header("Authorization", "Bearer " + auditorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + auditorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"failover\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.message").value("Permission denied: ic:adapter:switch"));

        mockMvc.perform(post("/api/v1/inventory/availability")
                .header("Authorization", "Bearer " + auditorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"RING-001\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value("Permission denied: ic:adapter:availability"));
    }

    @Test
    void landscapeShowsHonestHealthAuthorizationAndReadOnlyPayment() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/integrations/landscape")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andReturn();
        Map<String, Object> body = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) body.get("data");
        Map<String, Map<String, Object>> byId = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : rows) byId.put(String.valueOf(row.get("connectorId")), row);

        Map<String, Object> bound = byId.get("oms-baison");
        assertThat(bound.get("authorized")).isEqualTo(true);
        assertThat(bound.get("authorizationSource")).isEqualTo("BINDING");
        assertThat(bound.get("status")).isEqualTo("unknown");
        assertThat(bound.get("storedStatus")).isEqualTo("healthy");
        assertThat(bound.get("probed")).isEqualTo(false);
        assertThat(bound.get("healthSource")).isEqualTo("SIMULATED_UNPROBED");
        assertThat(bound.get("lastCheckedAt")).isNull();
        assertThat(bound.get("source")).isEqualTo("OMS_SIMULATOR:oms-baison");
        assertThat(bound.get("simulated")).isEqualTo(true);
        assertThat(bound.get("endpoint")).isEqualTo("sim://oms-baison");
        assertThat(bound.containsKey("timeoutMs")).isTrue();
        assertThat(bound.get("timeoutMs")).isNull();

        Map<String, Object> other = byId.get("oms-baozun");
        assertThat(other.get("authorized")).isEqualTo(false);
        assertThat(other.get("authorizationSource")).isEqualTo("NONE");
        assertThat(other.get("switchable")).isEqualTo(false);

        Map<String, Object> canary = byId.get("oms-baison-canary");
        assertThat(canary.get("authorized")).isEqualTo(true);
        assertThat(canary.get("authorizationSource")).isEqualTo("ADMIN");
        assertThat(canary.get("switchable")).isEqualTo(true);
        assertThat(canary.get("requiresHealthAck")).isEqualTo(true);
        assertThat(canary.get("healthGate")).isEqualTo("UNPROBED_ACK_REQUIRED");

        Map<String, Object> payment = byId.get("payment-alipay");
        assertThat(payment.get("readOnly")).isEqualTo(true);
        assertThat(String.valueOf(payment.get("readOnlyReason"))).contains("Payment Runtime");
    }

    @Test
    void effectiveOmsExposesBindingConfigurationAndTruthfulInterfaceCatalog() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/integrations/oms/effective")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.bound").value(true))
            .andExpect(jsonPath("$.data.connector.connectorId").value("oms-baison"))
            .andExpect(jsonPath("$.data.connector.endpoint").value("sim://oms-baison"))
            .andReturn();
        Map<String, Object> data = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
        Map<String, Object> effective = (Map<String, Object>) data.get("data");
        assertThat(effective.get("groupReadOnly")).isEqualTo(false);
        assertThat(effective.get("bindingUpdatedAt")).isNotNull();
        Map<String, Object> flags = (Map<String, Object>) effective.get("flags");
        assertThat(flags.get("callbackVerifyEnabled")).isEqualTo(true);
        assertThat(flags.get("callbackSecretConfigured")).isEqualTo(true);
        Map<String, Object> counts = (Map<String, Object>) effective.get("counts");
        assertThat(counts.get("total")).isEqualTo(11);
        assertThat(counts.get("active")).isEqualTo(3);
        assertThat(counts.get("passthrough")).isEqualTo(2);
        assertThat(counts.get("push")).isEqualTo(4);
        assertThat(counts.get("local")).isEqualTo(2);

        List<Map<String, Object>> interfaces = (List<Map<String, Object>>) effective.get("interfaces");
        Map<String, Map<String, Object>> byId = new java.util.LinkedHashMap<>();
        for (Map<String, Object> row : interfaces) byId.put(String.valueOf(row.get("id")), row);
        assertThat(byId.get("availability").get("category")).isEqualTo("passthrough");
        assertThat(byId.get("availability").get("state")).isEqualTo("SIMULATED");
        assertThat(byId.get("availability").get("target")).isEqualTo("POST /api/inventory/stock");
        assertThat(byId.get("fapiao-passthrough").get("category")).isEqualTo("passthrough");
        assertThat(byId.get("fapiao-passthrough").get("direction")).isEqualTo("CE_TO_OMS");
        assertThat(byId.get("fapiao-passthrough").get("state")).isEqualTo("NOT_WIRED");
        assertThat(byId.get("fapiao-query").get("category")).isEqualTo("local");
        assertThat(byId.get("fapiao-query").get("direction")).isEqualTo("LOCAL");
        assertThat(byId.get("fapiao-query").get("state")).isEqualTo("CONTRACT_ONLY");
        assertThat(byId.get("health-probe").get("category")).isEqualTo("active");
        assertThat(byId.get("health-probe").get("state")).isEqualTo("SIMULATED");
        assertThat(byId.get("order-handoff").get("state")).isEqualTo("LEGACY_COMPAT");
        assertThat(byId.get("push-baison-status").get("category")).isEqualTo("push");
        assertThat(byId.get("push-baison-status").get("state")).isEqualTo("ACTIVE");
        assertThat(byId.get("push-handoff-accepted").get("state")).isEqualTo("CONTRACT_ONLY");
        assertThat(byId.get("sellable-projection").get("category")).isEqualTo("local");
        assertThat(byId.get("sellable-projection").get("state")).isEqualTo("LOCAL");

        MvcResult groupResult = mockMvc.perform(get("/api/v1/integrations/oms/effective")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "group"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.groupReadOnly").value(true))
            .andExpect(jsonPath("$.data.bound").value(false))
            .andExpect(jsonPath("$.data.interfaces.length()").value(0))
            .andReturn();
        Map<String, Object> groupBody = objectMapper.readValue(groupResult.getResponse().getContentAsString(), Map.class);
        Map<String, Object> groupEffective = (Map<String, Object>) groupBody.get("data");
        assertThat(groupEffective.get("connector")).isNull();
    }

    @Test
    void effectiveAdapterExposesCatalogsAndHighlightsActiveConnectorsForEveryType() throws Exception {
        seedConnector("channel-tmall", "Tmall", "channel", "2.0.0", "healthy", true, "INTEGRATION");
        seedConnector("logi-sf", "SF Express", "logistics", "1.2.0", "healthy", true, "INTEGRATION");
        seedConnector("sap-po", "SAP-PO", "sap", "4.0.0", "healthy", true, "INTEGRATION");
        seedConnector("crm-webpower", "Webpower", "crm", "1.0.0", "disabled", true, "INTEGRATION");

        Map<String, String> expectedHighlight = Map.of(
            "payment", "payment-alipay",
            "channel", "channel-tmall",
            "logistics", "logi-sf",
            "sap", "sap-po");
        Map<String, Integer> expectedInterfaces = Map.of(
            "payment", 4, "channel", 7, "logistics", 5, "sap", 6, "crm", 7);
        for (String type : List.of("payment", "channel", "logistics", "sap", "crm")) {
            MvcResult result = mockMvc.perform(get("/api/v1/integrations/adapters/" + type + "/effective")
                    .header("Authorization", "Bearer " + integratorToken())
                    .header("X-CE-Tenant-Id", "maison-a")
                    .header("X-CE-Maison-Id", "maison-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value(type))
                .andReturn();
            Map<String, Object> body = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
            Map<String, Object> data = (Map<String, Object>) body.get("data");
            List<String> highlighted = (List<String>) data.get("highlightedConnectorIds");
            if (expectedHighlight.containsKey(type)) {
                assertThat(highlighted).contains(expectedHighlight.get(type));
            } else {
                assertThat(highlighted).isEmpty();
            }
            List<Map<String, Object>> interfaces = (List<Map<String, Object>>) data.get("interfaces");
            assertThat(interfaces).hasSize(expectedInterfaces.get(type));
            Map<String, Object> counts = (Map<String, Object>) data.get("counts");
            assertThat(counts.get("total")).isEqualTo(expectedInterfaces.get(type));
            if ("payment".equals(type)) {
                assertThat(interfaces.get(0).get("direction")).isEqualTo("CE_TO_EXTERNAL");
                assertThat(interfaces.get(0).get("state")).isEqualTo("EXTERNAL_OWNED");
            } else if ("channel".equals(type)) {
                assertThat(interfaces.get(0).get("state")).isEqualTo("CAPABILITY_ONLY");
            } else if ("logistics".equals(type)) {
                assertThat(interfaces).anyMatch(row -> "logi-route-callback".equals(row.get("id"))
                    && "NOT_WIRED".equals(row.get("state")));
            } else if ("sap".equals(type)) {
                assertThat(interfaces).anyMatch(row -> "sap-master-sales-context".equals(row.get("id"))
                    && "LOCAL".equals(row.get("state")));
            } else if ("crm".equals(type)) {
                assertThat(interfaces.get(0).get("state")).isEqualTo("INACTIVE");
            }
        }
        mockMvc.perform(get("/api/v1/integrations/adapters/unknown/effective")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void adapterInterfaceCatalogExposesAllTypesForDeveloperCenter() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/v1/integrations/adapter-interfaces/catalog")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andReturn();
        Map<String, Object> body = objectMapper.readValue(result.getResponse().getContentAsString(), Map.class);
        List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("data");
        assertThat(items).hasSize(40);
        Map<String, Long> byType = items.stream()
            .collect(java.util.stream.Collectors.groupingBy(
                row -> String.valueOf(row.get("adapterType")), java.util.stream.Collectors.counting()));
        assertThat(byType.get("oms")).isEqualTo(11L);
        assertThat(byType.get("payment")).isEqualTo(4L);
        assertThat(byType.get("channel")).isEqualTo(7L);
        assertThat(byType.get("logistics")).isEqualTo(5L);
        assertThat(byType.get("sap")).isEqualTo(6L);
        assertThat(byType.get("crm")).isEqualTo(7L);
        assertThat(items).allMatch(row -> row.get("id") != null && row.get("entry") != null);
    }

    @Test
    void groupWorkspaceIsReadOnlyAndCannotSwitchOrQueryAvailability() throws Exception {
        MvcResult landscape = mockMvc.perform(get("/api/v1/integrations/landscape")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "group"))
            .andExpect(status().isOk())
            .andReturn();
        Map<String, Object> body = objectMapper.readValue(landscape.getResponse().getContentAsString(), Map.class);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) body.get("data");
        for (Map<String, Object> row : rows) {
            assertEquals(true, row.get("readOnly"));
            assertEquals(true, row.get("scopeRestricted"));
            if ("oms".equals(row.get("type"))) {
                assertEquals(false, row.get("authorized"));
                assertEquals("GROUP_READ_ONLY", row.get("authorizationSource"));
                assertEquals(false, row.get("authorizationApplicable"));
                assertEquals(false, row.get("switchable"));
            }
        }

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "group")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison\",\"reason\":\"group attempt\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Group workspace is read-only")));

        mockMvc.perform(post("/api/v1/inventory/availability")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "group")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"RING-001\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Group workspace")));

        mockMvc.perform(get("/api/v1/inventory/sellable")
                .param("sku", "RING-001")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "group"))
            .andExpect(status().isForbidden());
    }

    @Test
    void switchValidationRejectsMissingReasonUnauthorizedConflictAndPayment() throws Exception {
        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("reason is required")));

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baozun\",\"reason\":\"cross brand\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("already bound to another Maison")));

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-b")
                .header("X-CE-Maison-Id", "maison-b")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"not authorized b\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("not authorized for this Maison")));

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"payment-alipay\",\"reason\":\"payment write\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Payment Runtime")));

        // No rejected request may mutate the binding or write history/audit rows.
        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms").orElseThrow();
        assertEquals("oms-baison", binding.getConnectorId());
        assertEquals(0, switchHistoryRepository.count());
        assertEquals(0, messageAuditRepository.count());
    }

    @Test
    void switchIsAtomicAuditedAndIdempotent() throws Exception {
        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"canary rollout\","
                    + "\"instanceId\":\"oms-baison-canary-nonprod\",\"acknowledgeUnprobed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.connectorId").value("oms-baison-canary"))
            .andExpect(jsonPath("$.data.fromConnectorId").value("oms-baison"))
            .andExpect(jsonPath("$.data.reason").value("canary rollout"))
            .andExpect(jsonPath("$.data.operatedBy").value("integrator-user"))
            .andExpect(jsonPath("$.data.idempotent").value(false));

        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms").orElseThrow();
        assertEquals("oms-baison-canary", binding.getConnectorId());
        assertEquals(true, binding.getAuthorized());
        assertEquals(1, switchHistoryRepository.count());
        OmsSwitchHistory history = switchHistoryRepository.findAll().get(0);
        assertEquals("oms-baison", history.getFromConnectorId());
        assertEquals("oms-baison-canary", history.getToConnectorId());
        assertEquals("canary rollout", history.getReason());
        assertEquals("integrator-user", history.getOperatedBy());
        assertEquals("maison-a", history.getMaisonId());
        assertThat(messageAuditRepository.findAll()).hasSize(1);

        // Idempotent retry must not duplicate history/audit or mutate the binding again.
        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"retry\","
                    + "\"instanceId\":\"oms-baison-canary-nonprod\",\"acknowledgeUnprobed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.idempotent").value(true))
            .andExpect(jsonPath("$.data.historyId").value(org.hamcrest.Matchers.nullValue()));

        assertEquals(1, switchHistoryRepository.count());
        assertEquals(1, messageAuditRepository.count());

        mockMvc.perform(get("/api/v1/integrations/oms/history")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].toConnectorId").value("oms-baison-canary"))
            .andExpect(jsonPath("$.data[0].reason").value("canary rollout"))
            .andExpect(jsonPath("$.data[0].operatedBy").value("integrator-user"));

        mockMvc.perform(get("/api/v1/integrations/oms/history/page")
                .param("page", "0").param("size", "5")
                .param("connectorId", "oms-baison-canary")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.total").value(1))
            .andExpect(jsonPath("$.data.items[0].toConnectorId").value("oms-baison-canary"))
            .andExpect(jsonPath("$.data.hasNext").value(false));

        mockMvc.perform(get("/api/v1/integrations/oms/history/export")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.containsString("toConnectorId")))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                .string(org.hamcrest.Matchers.containsString("canary rollout")));
    }

    @Test
    void governanceAuditEventsAreStoredLocallyAndReadableByInternalTokenOnly() throws Exception {
        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .header("X-CE-Workspace-Id", "maison-cartier")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"audit pull test\","
                    + "\"instanceId\":\"oms-baison-canary-nonprod\",\"acknowledgeUnprobed\":true}"))
            .andExpect(status().isOk());

        mockMvc.perform(get("/internal/integrations/audit-events")
                .header("X-Internal-Service-Token", "wrong-token"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/internal/integrations/audit-events")
                .header("X-Internal-Service-Token", "test-internal-token")
                .param("limit", "20"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].action").value("OMS_SWITCH"))
            .andExpect(jsonPath("$.data[0].entityType").value("CONNECTOR_BINDING"))
            .andExpect(jsonPath("$.data[0].tenantId").value("maison-a"))
            .andExpect(jsonPath("$.data[0].workspaceId").value("maison-cartier"));
    }

    @Test
    void simulatedProbeIsHonestAndDoesNotPersistLiveHealth() throws Exception {
        mockMvc.perform(post("/api/v1/integrations/connectors/oms-baison/probe")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.probed").value(false))
            .andExpect(jsonPath("$.data.skipped").value(true))
            .andExpect(jsonPath("$.data.healthSource").value("SIMULATED_UNPROBED"))
            .andExpect(jsonPath("$.data.status").value("unknown"));
        assertEquals(0, healthCheckRepository.count());
        mockMvc.perform(get("/api/v1/integrations/landscape")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[0].probed").value(false));
    }

    @Test
    void liveHealthProbePersistsAndSatisfiesSwitchHealthGate() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
            new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Connector live = new Connector();
            live.setId("oms-live");
            live.setName("OMS Live");
            live.setType("oms");
            live.setVersion("9.0.0");
            live.setStatus("unknown");
            live.setSimulated(false);
            live.setOwner("INTEGRATION");
            connectorRepository.save(live);
            ConnectorInstance inst = new ConnectorInstance();
            inst.setId("oms-live-prod");
            inst.setConnectorId("oms-live");
            inst.setEnvironment("prod");
            inst.setEndpoint(base);
            inst.setStatus("unknown");
            inst.setVersion("9.0.0");
            inst.setSimulated(false);
            inst.setProvider("GENERIC");
            inst.setMappingProfile("BAISON_V1");
            inst.setAuthMode("NONE");
            inst.setHealthPath("/health");
            instanceRepository.save(inst);
            seedAuthorization("maison-a", "maison-a", "oms-live", "ADMIN");

            mockMvc.perform(post("/api/v1/integrations/connectors/oms-live/probe")
                    .param("instanceId", "oms-live-prod")
                    .header("Authorization", "Bearer " + integratorToken())
                    .header("X-CE-Tenant-Id", "maison-a")
                    .header("X-CE-Maison-Id", "maison-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.probed").value(true))
                .andExpect(jsonPath("$.data.status").value("healthy"))
                .andExpect(jsonPath("$.data.healthSource").value("PROBE"));

            mockMvc.perform(get("/api/v1/integrations/landscape")
                    .header("Authorization", "Bearer " + integratorToken())
                    .header("X-CE-Tenant-Id", "maison-a")
                    .header("X-CE-Maison-Id", "maison-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.connectorId=='oms-live')].status").value("healthy"))
                .andExpect(jsonPath("$.data[?(@.connectorId=='oms-live')].probed").value(true))
                .andExpect(jsonPath("$.data[?(@.connectorId=='oms-live')].healthSource").value("PROBE"));

            mockMvc.perform(post("/api/v1/integrations/oms/switch")
                    .header("Authorization", "Bearer " + integratorToken())
                    .header("X-CE-Tenant-Id", "maison-a")
                    .header("X-CE-Maison-Id", "maison-a")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"connectorId\":\"oms-live\",\"reason\":\"promote live\","
                        + "\"instanceId\":\"oms-live-prod\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.instanceId").value("oms-live-prod"));
            assertThat(operationEventRepository.findAll()).anyMatch(e -> "probe".equals(e.getAction())
                && "oms-live".equals(e.getConnectorId()) && "COMPLETED".equals(e.getStatus()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void multiEnvironmentInstanceSelectionAndSwitchBindingAreConsistent() throws Exception {
        ConnectorInstance prod = new ConnectorInstance();
        prod.setId("oms-baison-canary-prod");
        prod.setConnectorId("oms-baison-canary");
        prod.setEnvironment("prod");
        prod.setEndpoint("sim://oms-baison-canary-prod");
        prod.setStatus("healthy");
        prod.setVersion("2.2.0");
        prod.setSimulated(true);
        instanceRepository.save(prod);

        mockMvc.perform(get("/api/v1/integrations/landscape")
                .param("environment", "prod")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data[?(@.connectorId=='oms-baison-canary')].instanceId")
                .value("oms-baison-canary-prod"))
            .andExpect(jsonPath("$.data[?(@.connectorId=='oms-baison-canary')].environment").value("prod"));

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"prod switch\","
                    + "\"instanceId\":\"oms-baison-canary-prod\",\"environment\":\"prod\","
                    + "\"acknowledgeUnprobed\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.instanceId").value("oms-baison-canary-prod"));

        MaisonConnectorBinding binding = bindingRepository
            .findByTenantIdAndMaisonIdAndConnectorType("maison-a", "maison-a", "oms").orElseThrow();
        assertEquals("oms-baison-canary-prod", binding.getInstanceId());

        mockMvc.perform(post("/api/v1/integrations/oms/switch")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"connectorId\":\"oms-baison-canary\",\"reason\":\"wrong env\","
                    + "\"instanceId\":\"oms-baison-canary-prod\",\"environment\":\"sit\","
                    + "\"acknowledgeUnprobed\":true}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("environment does not match")));
    }

    @Test
    void declarativeConfigValidateAndApplyAreGovernedAndRejectUnsafeInputs() throws Exception {
        String valid = "{\"connectors\":[{\"id\":\"oms-new\",\"name\":\"OMS New\","
            + "\"type\":\"oms\",\"version\":\"1.0.0\",\"instances\":[{\"id\":\"oms-new-prod\","
            + "\"environment\":\"prod\",\"endpoint\":\"https://oms.example.test\","
            + "\"provider\":\"GENERIC\",\"mappingProfile\":\"BAISON_V1\","
            + "\"authMode\":\"BEARER\",\"credentialRef\":\"env:OMS_NEW_TOKEN\"}]}]}";
        mockMvc.perform(post("/api/v1/integrations/connectors/config/validate")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content(valid))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.dryRun").value(true));
        assertThat(connectorRepository.findById("oms-new")).isEmpty();

        mockMvc.perform(post("/api/v1/integrations/connectors/config/apply")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content(valid))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.valid").value(true))
            .andExpect(jsonPath("$.data.applied").value(true));
        ConnectorInstance saved = instanceRepository.findById("oms-new-prod").orElseThrow();
        assertEquals("env:OMS_NEW_TOKEN", saved.getCredentialRef());
        assertEquals("DECLARATIVE_API", saved.getConfigSource());
        assertEquals("BAISON_V1", saved.getMappingProfile());

        String payment = "{\"connectors\":[{\"id\":\"pay-x\",\"name\":\"Pay X\","
            + "\"type\":\"payment\",\"version\":\"1.0.0\",\"instances\":[{\"id\":\"pay-x-prod\","
            + "\"environment\":\"prod\",\"endpoint\":\"https://pay.example.test\"}]}]}";
        mockMvc.perform(post("/api/v1/integrations/connectors/config/validate")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .contentType(MediaType.APPLICATION_JSON)
                .content(payment))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.valid").value(false))
            .andExpect(jsonPath("$.data.errors[0]").value(org.hamcrest.Matchers.containsString("Payment connectors")));
    }

    @Test
    void availabilityCarriesFullStandardFieldsAndNeverCachesFailuresAsAvailable() throws Exception {
        mockMvc.perform(post("/api/v1/inventory/availability")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .header("X-CE-Market-Id", "cn")
                .header("X-CE-Selling-Entity-Id", "SE-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"RING-001\",\"quantity\":2,\"channel\":\"web\",\"nodeCode\":\"N1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("AVAILABLE"))
            .andExpect(jsonPath("$.data.available").value(true))
            .andExpect(jsonPath("$.data.source").value("OMS_SIMULATOR:oms-baison"))
            .andExpect(jsonPath("$.data.simulated").value(true))
            .andExpect(jsonPath("$.data.mappedFrom").value("BAISON_V1"))
            .andExpect(jsonPath("$.data.nodeCode").value("N1"))
            .andExpect(jsonPath("$.data.channel").value("web"))
            .andExpect(jsonPath("$.data.sellingEntityId").value("SE-1"))
            .andExpect(jsonPath("$.data.marketId").value("cn"))
            .andExpect(jsonPath("$.data.tenantId").value("maison-a"))
            .andExpect(jsonPath("$.data.maisonId").value("maison-a"))
            .andExpect(jsonPath("$.data.retryable").value(false))
            .andExpect(jsonPath("$.data.explicitReject").value(false))
            .andExpect(jsonPath("$.data.cacheable").value(true))
            .andExpect(jsonPath("$.data.inventoryPromise").value(false))
            .andExpect(jsonPath("$.data.allocationImplemented").value(false))
            .andExpect(jsonPath("$.data.observedAt").exists())
            .andExpect(jsonPath("$.data.expiresAt").exists())
            .andExpect(jsonPath("$.data.version").exists());

        mockMvc.perform(get("/api/v1/inventory/sellable")
                .param("sku", "RING-001")
                .param("channel", "web")
                .param("nodeCode", "N1")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .header("X-CE-Market-Id", "cn")
                .header("X-CE-Selling-Entity-Id", "SE-1"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("AVAILABLE"))
            .andExpect(jsonPath("$.data.source").value("OMS_SIMULATOR:oms-baison"));

        mockMvc.perform(post("/api/v1/inventory/availability")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .header("X-CE-Market-Id", "cn")
                .header("X-CE-Selling-Entity-Id", "SE-1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sku\":\"RING-001\",\"quantity\":2,\"channel\":\"web\",\"nodeCode\":\"N1\",\"simulateResult\":\"timeout\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("TIMEOUT"))
            .andExpect(jsonPath("$.data.available").value(false))
            .andExpect(jsonPath("$.data.retryable").value(true))
            .andExpect(jsonPath("$.data.explicitReject").value(false))
            .andExpect(jsonPath("$.data.cacheable").value(false))
            .andExpect(jsonPath("$.data.projectionId").value(org.hamcrest.Matchers.nullValue()));

        mockMvc.perform(get("/api/v1/inventory/sellable")
                .param("sku", "RING-001")
                .param("channel", "web")
                .param("nodeCode", "N1")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a")
                .header("X-CE-Market-Id", "cn")
                .header("X-CE-Selling-Entity-Id", "SE-1"))
            .andExpect(status().isNotFound());
    }

    @Test
    void spokesReadinessIsPermissionGatedAndReportsHonestNonLiveDefaults() throws Exception {
        assertPermission("spokes", "ic:adapter:view");

        mockMvc.perform(get("/api/v1/integrations/spokes")
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/v1/integrations/spokes")
                .header("Authorization", "Bearer " + token("u-ops", "ops-user", "ops"))
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.message").value("Permission denied: ic:adapter:view"));

        mockMvc.perform(get("/api/v1/integrations/spokes")
                .header("Authorization", "Bearer " + integratorToken())
                .header("X-CE-Tenant-Id", "maison-a")
                .header("X-CE-Maison-Id", "maison-a"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value("200"))
            .andExpect(jsonPath("$.traceId").exists())
            .andExpect(jsonPath("$.data.spokes.length()").value(7))
            .andExpect(jsonPath("$.data.spokes[0].key").value("oms"))
            .andExpect(jsonPath("$.data.spokes[0].mode").value("simulated"))
            .andExpect(jsonPath("$.data.spokes[0].enabled").value(true))
            .andExpect(jsonPath("$.data.spokes[0].endpointConfigured").value(false))
            .andExpect(jsonPath("$.data.spokes[0].credentialConfigured").value(false))
            .andExpect(jsonPath("$.data.spokes[0].failClosed").value(false))
            .andExpect(jsonPath("$.data.spokes[1].key").value("crm"))
            .andExpect(jsonPath("$.data.spokes[1].mode").value("simulated"))
            .andExpect(jsonPath("$.data.spokes[2].key").value("ocp"))
            .andExpect(jsonPath("$.data.spokes[2].mode").value("disabled"))
            .andExpect(jsonPath("$.data.spokes[2].enabled").value(false))
            .andExpect(jsonPath("$.data.spokes[3].key").value("carrier"))
            .andExpect(jsonPath("$.data.spokes[3].mode").value("simulated"))
            .andExpect(jsonPath("$.data.spokes[4].key").value("fapiao"))
            .andExpect(jsonPath("$.data.spokes[4].mode").value("disabled"))
            .andExpect(jsonPath("$.data.spokes[5].key").value("marketplace2"))
            .andExpect(jsonPath("$.data.spokes[5].mode").value("disabled"))
            .andExpect(jsonPath("$.data.spokes[6].key").value("antifraud"))
            .andExpect(jsonPath("$.data.spokes[6].mode").value("simulated"))
            .andExpect(jsonPath("$.data.spokes[?(@.failClosed==true)]").isEmpty());
    }
}
