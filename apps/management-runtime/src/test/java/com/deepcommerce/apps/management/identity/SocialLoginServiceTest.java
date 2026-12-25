package com.deepcommerce.apps.management.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SocialLoginServiceTest {

    private HttpServer server;
    private SocialLoginService service;
    private final Map<String, SocialLoginState> states = new LinkedHashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        System.setProperty("TEST_SOCIAL_SECRET", "social-client-secret");
        SocialLoginStateRepository repository = mock(SocialLoginStateRepository.class);
        when(repository.save(any(SocialLoginState.class))).thenAnswer(inv -> {
            SocialLoginState state = inv.getArgument(0);
            if (state.getId() == null) state.setId((long) states.size() + 1);
            states.put(state.getState(), state);
            return state;
        });
        when(repository.findByState(any())).thenAnswer(inv -> Optional.ofNullable(states.get(inv.getArgument(0))));

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/token", exchange -> {
            String form = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean valid = form.contains("grant_type=authorization_code")
                && form.contains("code=mock-code")
                && form.contains("client_secret=social-client-secret")
                && form.contains("code_verifier=");
            byte[] body = (valid
                ? "{\"access_token\":\"mock-access-token\",\"token_type\":\"Bearer\",\"id_token\":\"mock-id-token\"}"
                : "{\"error\":\"invalid_grant\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(valid ? 200 : 400, body.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        server.createContext("/userinfo", exchange -> {
            boolean authorized = "Bearer mock-access-token".equals(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = (authorized
                ? "{\"sub\":\"social-user-1\",\"preferred_username\":\"alice\",\"email\":\"alice@example.invalid\"}"
                : "{\"error\":\"unauthorized\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(authorized ? 200 : 401, body.length);
            try (OutputStream os = exchange.getResponseBody()) { os.write(body); }
        });
        server.start();

        service = new SocialLoginService(repository, new ObjectMapper(), new StandardEnvironment());
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "provider", "keycloak");
        ReflectionTestUtils.setField(service, "authorizationEndpoint", "https://idp.example.invalid/authorize");
        ReflectionTestUtils.setField(service, "tokenEndpoint", "http://127.0.0.1:" + port + "/token");
        ReflectionTestUtils.setField(service, "userinfoEndpoint", "http://127.0.0.1:" + port + "/userinfo");
        ReflectionTestUtils.setField(service, "clientId", "commerce-admin");
        ReflectionTestUtils.setField(service, "clientSecretRef", "env:TEST_SOCIAL_SECRET");
        ReflectionTestUtils.setField(service, "redirectUri", "http://127.0.0.1:8104/callback");
        ReflectionTestUtils.setField(service, "stateTtlSeconds", 300L);
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
        System.clearProperty("TEST_SOCIAL_SECRET");
    }

    @Test
    void authorizeBuildsPkceUrlAndCallbackValidatesStateAndUserinfo() {
        Map<String, Object> authorize = service.authorize();
        String url = String.valueOf(authorize.get("authorizationUrl"));
        assertTrue(url.contains("code_challenge="), url);
        assertTrue(url.contains("code_challenge_method=S256"), url);
        String state = String.valueOf(authorize.get("state"));
        assertTrue(states.containsKey(state));

        Map<String, Object> callback = service.callback("mock-code", state, null);
        assertEquals(true, callback.get("authenticated"));
        assertEquals("social-user-1", callback.get("subject"));
        assertEquals("alice", callback.get("username"));
        assertTrue(states.get(state).getConsumed());

        DcException replay = assertThrows(DcException.class, () -> service.callback("mock-code", state, null));
        assertEquals(DcErrorCode.FORBIDDEN, replay.getErrorCode());
        assertTrue(replay.getMessage().contains("already been used"));
    }

    @Test
    void invalidStateAndProviderErrorAreRejected() {
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class,
            () -> service.callback("mock-code", "unknown-state", null)).getErrorCode());
        assertEquals(DcErrorCode.UNAUTHORIZED, assertThrows(DcException.class,
            () -> service.callback(null, null, "access_denied")).getErrorCode());
    }

    @Test
    void disabledAndMissingConfigFailClosed() {
        ReflectionTestUtils.setField(service, "enabled", false);
        DcException disabled = assertThrows(DcException.class, service::authorize);
        assertEquals(DcErrorCode.FORBIDDEN, disabled.getErrorCode());
        Map<String, Object> status = service.status();
        assertEquals(false, status.get("ready"));

        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "tokenEndpoint", "");
        DcException missing = assertThrows(DcException.class, service::authorize);
        assertEquals(DcErrorCode.DEPENDENCY_UNAVAILABLE, missing.getErrorCode());
        assertTrue(String.valueOf(missing.getMessage()).contains("token-endpoint"));
    }
}
