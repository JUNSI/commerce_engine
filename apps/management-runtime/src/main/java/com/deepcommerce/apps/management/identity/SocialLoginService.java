package com.deepcommerce.apps.management.identity;

import com.deepcommerce.common.web.audit.SiemAuditForwarder;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.trace.TraceContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Social/OIDC login broker helper gated by ce.identity.social-login.enabled (default false).
 * Builds an authorization URL with state/nonce/PKCE, stores one-time state, exchanges the
 * code at the IdP token endpoint and validates the access token through the userinfo
 * endpoint. Callback state is single-use and expires; missing configuration fails closed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SocialLoginService {

    private final SocialLoginStateRepository stateRepository;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    @Autowired(required = false)
    private SiemAuditForwarder auditForwarder;

    @Value("${ce.identity.social-login.enabled:false}")
    private boolean enabled;

    @Value("${ce.identity.social-login.provider:keycloak}")
    private String provider;

    @Value("${ce.identity.social-login.authorization-endpoint:}")
    private String authorizationEndpoint;

    @Value("${ce.identity.social-login.token-endpoint:}")
    private String tokenEndpoint;

    @Value("${ce.identity.social-login.userinfo-endpoint:}")
    private String userinfoEndpoint;

    @Value("${ce.identity.social-login.client-id:}")
    private String clientId;

    @Value("${ce.identity.social-login.client-secret-ref:}")
    private String clientSecretRef;

    @Value("${ce.identity.social-login.redirect-uri:}")
    private String redirectUri;

    @Value("${ce.identity.social-login.scopes:openid profile email}")
    private String scopes;

    @Value("${ce.identity.social-login.timeout-ms:2500}")
    private long timeoutMs;

    @Value("${ce.identity.social-login.state-ttl-seconds:300}")
    private long stateTtlSeconds;

    public Map<String, Object> status() {
        List<String> missing = missingConfig();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("provider", provider);
        out.put("ready", enabled && missing.isEmpty());
        out.put("missing", missing);
        out.put("secretConfigured", !isBlank(clientSecretRef) && !isBlank(resolveCredential(clientSecretRef)));
        return out;
    }

    public Map<String, Object> authorize() {
        requireReady();
        String codeVerifier = base64Url((UUID.randomUUID().toString() + UUID.randomUUID())
            .getBytes(StandardCharsets.UTF_8));
        String codeChallenge = base64Url(sha256(codeVerifier));
        String state = UUID.randomUUID().toString().replace("-", "");
        String nonce = UUID.randomUUID().toString().replace("-", "");
        SocialLoginState entity = new SocialLoginState();
        entity.setState(state);
        entity.setNonce(nonce);
        entity.setCodeVerifier(codeVerifier);
        entity.setProvider(provider);
        entity.setRedirectUri(redirectUri);
        entity.setConsumed(false);
        entity.setExpiresAt(LocalDateTime.now().plusSeconds(Math.max(stateTtlSeconds, 30)));
        stateRepository.save(entity);
        String url = authorizationEndpoint
            + (authorizationEndpoint.contains("?") ? "&" : "?")
            + "client_id=" + enc(clientId)
            + "&redirect_uri=" + enc(redirectUri)
            + "&response_type=code"
            + "&scope=" + enc(scopes)
            + "&state=" + enc(state)
            + "&nonce=" + enc(nonce)
            + "&code_challenge=" + enc(codeChallenge)
            + "&code_challenge_method=S256";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("provider", provider);
        out.put("authorizationUrl", url);
        out.put("state", state);
        out.put("expiresAt", entity.getExpiresAt());
        out.put("pkce", "S256");
        audit("SOCIAL_LOGIN_AUTHORIZE", state, "SUCCESS", "provider=" + provider);
        return out;
    }

    public Map<String, Object> callback(String code, String state, String error) {
        requireReady();
        if (!isBlank(error)) {
            audit("SOCIAL_LOGIN_CALLBACK", state, "FAILURE", "provider error=" + error);
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Identity provider rejected login: " + error);
        }
        if (isBlank(code) || isBlank(state)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "code and state are required");
        }
        SocialLoginState entity = stateRepository.findByState(state.trim())
            .orElseThrow(() -> new DcException(DcErrorCode.FORBIDDEN, "Invalid or unknown OIDC state"));
        if (Boolean.TRUE.equals(entity.getConsumed())) {
            audit("SOCIAL_LOGIN_CALLBACK", state, "FAILURE", "state replay");
            throw new DcException(DcErrorCode.FORBIDDEN, "OIDC state has already been used");
        }
        if (entity.getExpiresAt() == null || entity.getExpiresAt().isBefore(LocalDateTime.now())) {
            audit("SOCIAL_LOGIN_CALLBACK", state, "FAILURE", "state expired");
            throw new DcException(DcErrorCode.FORBIDDEN, "OIDC state has expired");
        }
        entity.setConsumed(true);
        stateRepository.save(entity);
        String secret = resolveCredential(clientSecretRef);
        if (secret == null || secret.isBlank()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Social login client secret reference could not be resolved");
        }
        try {
            String form = "grant_type=authorization_code"
                + "&code=" + enc(code)
                + "&redirect_uri=" + enc(entity.getRedirectUri())
                + "&client_id=" + enc(clientId)
                + "&client_secret=" + enc(secret)
                + "&code_verifier=" + enc(entity.getCodeVerifier());
            HttpRequest tokenRequest = HttpRequest.newBuilder(URI.create(tokenEndpoint))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
            HttpResponse<String> tokenResponse = httpClient.send(tokenRequest, HttpResponse.BodyHandlers.ofString());
            if (tokenResponse.statusCode() < 200 || tokenResponse.statusCode() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC token endpoint returned HTTP " + tokenResponse.statusCode());
            }
            Map<String, Object> tokens = objectMapper.readValue(tokenResponse.body(),
                new TypeReference<Map<String, Object>>() {});
            String accessToken = text(tokens.get("access_token"));
            if (accessToken == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC token response did not include access_token");
            }
            HttpRequest userinfoRequest = HttpRequest.newBuilder(URI.create(userinfoEndpoint))
                .timeout(Duration.ofMillis(Math.max(timeoutMs, 100)))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/json")
                .GET().build();
            HttpResponse<String> userinfoResponse = httpClient.send(userinfoRequest, HttpResponse.BodyHandlers.ofString());
            if (userinfoResponse.statusCode() < 200 || userinfoResponse.statusCode() >= 300) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC userinfo endpoint returned HTTP " + userinfoResponse.statusCode());
            }
            Map<String, Object> userinfo = objectMapper.readValue(userinfoResponse.body(),
                new TypeReference<Map<String, Object>>() {});
            String subject = text(userinfo.get("sub"));
            if (subject == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC userinfo response missing subject");
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("authenticated", true);
            out.put("provider", entity.getProvider());
            out.put("subject", subject);
            out.put("username", text(userinfo.get("preferred_username")));
            out.put("email", text(userinfo.get("email")));
            out.put("name", text(userinfo.get("name")));
            out.put("tokenType", text(tokens.get("token_type")));
            out.put("stateConsumed", true);
            audit("SOCIAL_LOGIN_CALLBACK", subject, "SUCCESS", "provider=" + entity.getProvider());
            return out;
        } catch (DcException e) {
            audit("SOCIAL_LOGIN_CALLBACK", state, "FAILURE", e.getMessage());
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "OIDC callback interrupted");
        } catch (Exception e) {
            audit("SOCIAL_LOGIN_CALLBACK", state, "FAILURE", e.getClass().getSimpleName());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OIDC callback failed: " + e.getClass().getSimpleName());
        }
    }

    private void requireReady() {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN, "social login module disabled");
        }
        List<String> missing = missingConfig();
        if (!missing.isEmpty()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Social login is not configured; missing: " + String.join(", ", missing));
        }
        if (resolveCredential(clientSecretRef) == null) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Social login client secret reference could not be resolved: " + clientSecretRef);
        }
    }

    private List<String> missingConfig() {
        List<String> missing = new ArrayList<>();
        if (isBlank(authorizationEndpoint)) missing.add("authorization-endpoint");
        if (isBlank(tokenEndpoint)) missing.add("token-endpoint");
        if (isBlank(userinfoEndpoint)) missing.add("userinfo-endpoint");
        if (isBlank(clientId)) missing.add("client-id");
        if (isBlank(clientSecretRef)) missing.add("client-secret-ref");
        if (isBlank(redirectUri)) missing.add("redirect-uri");
        return missing;
    }

    private String resolveCredential(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String trimmed = ref.trim();
        String name;
        if (trimmed.startsWith("env:")) {
            name = trimmed.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) value = environment.getProperty(name);
            return value;
        }
        if (trimmed.startsWith("config:") || trimmed.startsWith("secret:")) {
            name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
            if (name.isEmpty()) return null;
            return environment.getProperty(name);
        }
        return null;
    }

    private void audit(String action, String subject, String outcome, String detail) {
        if (auditForwarder == null) return;
        try {
            auditForwarder.emit("deployment", subject, action, "SOCIAL_LOGIN", subject, outcome, detail,
                TraceContext.getTraceId().orElse(null));
        } catch (Exception ignored) {
            // audit forwarder failures never fake a login result
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
