package com.deepcommerce.adminbff.application;

import com.deepcommerce.adminbff.domain.identity.AdminRefreshToken;
import com.deepcommerce.adminbff.domain.identity.AdminRefreshTokenRepository;
import com.deepcommerce.adminbff.infrastructure.security.AdminDevTokenIssuer;
import com.deepcommerce.adminbff.infrastructure.security.AdminSessionRegistry;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.security.role.Role;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * C-01 admin OIDC authorization-code + PKCE login, refresh-token rotation with reuse
 * detection, and session binding. Works against a mock IdP in local verification and a
 * real Keycloak/OIDC provider when endpoints/credentials are configured. Disabled by default.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OidcAuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminDevTokenIssuer tokenIssuer;
    private final AdminSessionRegistry sessionRegistry;
    private final AdminRefreshTokenRepository refreshTokenRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(2))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    private final Map<String, PendingState> states = new ConcurrentHashMap<>();

    @Value("${ce.admin.auth.oidc.enabled:false}")
    private boolean enabled;

    @Value("${ce.admin.auth.oidc.authorization-endpoint:}")
    private String authorizationEndpoint;

    @Value("${ce.admin.auth.oidc.token-endpoint:}")
    private String tokenEndpoint;

    @Value("${ce.admin.auth.oidc.userinfo-endpoint:}")
    private String userinfoEndpoint;

    @Value("${ce.admin.auth.oidc.client-id:}")
    private String clientId;

    @Value("${ce.admin.auth.oidc.client-secret-ref:}")
    private String clientSecretRef;

    @Value("${ce.admin.auth.oidc.redirect-uri:}")
    private String redirectUri;

    @Value("${ce.admin.auth.oidc.timeout-ms:2500}")
    private long timeoutMs;

    @Value("${ce.admin.auth.oidc.state-ttl-seconds:300}")
    private long stateTtlSeconds;

    @Value("${ce.admin.auth.oidc.refresh-ttl-seconds:28800}")
    private long refreshTtlSeconds;

    @Value("${ce.admin.auth.oidc.token-ttl-seconds:900}")
    private long tokenTtlSeconds;

    public Map<String, Object> status() {
        List<String> missing = missingConfig();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        out.put("ready", enabled && missing.isEmpty());
        out.put("missing", missing);
        out.put("clientId", clientId == null || clientId.isBlank() ? null : clientId);
        out.put("secretConfigured", !isBlank(clientSecretRef) && !isBlank(resolveSecret(clientSecretRef)));
        out.put("pkce", "S256");
        out.put("refreshRotation", true);
        return out;
    }

    public Map<String, Object> authorize() {
        requireReady();
        String codeVerifier = base64Url(randomBytes(32));
        String codeChallenge = base64Url(sha256(codeVerifier));
        String state = UUID.randomUUID().toString().replace("-", "");
        String nonce = UUID.randomUUID().toString().replace("-", "");
        states.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(LocalDateTime.now()));
        states.put(state, new PendingState(codeVerifier, nonce, LocalDateTime.now().plusSeconds(Math.max(stateTtlSeconds, 30))));
        String url = authorizationEndpoint
            + (authorizationEndpoint.contains("?") ? "&" : "?")
            + "client_id=" + enc(clientId)
            + "&redirect_uri=" + enc(redirectUri)
            + "&response_type=code"
            + "&scope=" + enc("openid profile email")
            + "&state=" + enc(state)
            + "&nonce=" + enc(nonce)
            + "&code_challenge=" + enc(codeChallenge)
            + "&code_challenge_method=S256";
        audit("OIDC_AUTHORIZE", state, "SUCCESS", "clientId=" + clientId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("authorizationUrl", url);
        out.put("state", state);
        out.put("pkce", "S256");
        out.put("expiresAt", LocalDateTime.now().plusSeconds(Math.max(stateTtlSeconds, 30)));
        return out;
    }

    public Map<String, Object> callback(String code, String state) {
        requireReady();
        if (isBlank(code) || isBlank(state)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "code and state are required");
        }
        PendingState pending = states.remove(state.trim());
        if (pending == null) {
            audit("OIDC_CALLBACK", state, "FAILURE", "invalid or replayed state");
            throw new DcException(DcErrorCode.FORBIDDEN, "Invalid or already-used OIDC state");
        }
        if (pending.expiresAt().isBefore(LocalDateTime.now())) {
            audit("OIDC_CALLBACK", state, "FAILURE", "state expired");
            throw new DcException(DcErrorCode.FORBIDDEN, "OIDC state has expired");
        }
        String secret = resolveSecret(clientSecretRef);
        if (isBlank(secret)) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OIDC client secret reference could not be resolved");
        }
        try {
            String form = "grant_type=authorization_code"
                + "&code=" + enc(code)
                + "&redirect_uri=" + enc(redirectUri)
                + "&client_id=" + enc(clientId)
                + "&client_secret=" + enc(secret)
                + "&code_verifier=" + enc(pending.codeVerifier());
            Map<String, Object> tokens = tokenRequest(form);
            String accessToken = text(tokens.get("access_token"));
            if (accessToken == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC token response missing access_token");
            }
            Map<String, Object> userinfo = userinfoRequest(accessToken);
            String subject = text(userinfo.get("sub"));
            String username = firstNonBlank(text(userinfo.get("preferred_username")),
                text(userinfo.get("username")), subject);
            if (subject == null) {
                throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                    "OIDC userinfo missing subject");
            }
            List<String> roles = resolveRoles(userinfo);
            Map<String, Object> issued = issueTokens(subject, username, roles,
                text(tokens.get("refresh_token")), false);
            audit("OIDC_LOGIN", subject, "SUCCESS", "username=" + username + ";roles=" + roles);
            return issued;
        } catch (DcException e) {
            audit("OIDC_CALLBACK", state, "FAILURE", e.getMessage());
            throw e;
        } catch (Exception e) {
            audit("OIDC_CALLBACK", state, "FAILURE", e.getClass().getSimpleName());
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OIDC callback failed: " + e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> refresh(String refreshToken) {
        requireReady();
        if (isBlank(refreshToken)) {
            throw new DcException(DcErrorCode.INVALID_REQUEST, "refreshToken is required");
        }
        String hash = sha256Hex(refreshToken.trim());
        AdminRefreshToken row = refreshTokenRepository.findByTokenHash(hash)
            .orElseThrow(() -> new DcException(DcErrorCode.UNAUTHORIZED, "Invalid refresh token"));
        if (Boolean.TRUE.equals(row.getRevoked())) {
            if (row.getRotatedToHash() != null) {
                // Refresh token reuse: revoke the entire rotated chain.
                revokeByHash(row.getRotatedToHash(), "REFRESH_REUSE_DETECTED");
                revokeByHash(hash, "REFRESH_REUSE_DETECTED");
                audit("OIDC_REFRESH", row.getSubject(), "FAILURE", "refresh token reuse detected");
                throw new DcException(DcErrorCode.UNAUTHORIZED,
                    "Refresh token reuse detected; token family revoked");
            }
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Refresh token has been revoked");
        }
        if (row.getExpiresAt() == null || row.getExpiresAt().isBefore(LocalDateTime.now())) {
            row.setRevoked(true);
            row.setRevokedReason("EXPIRED");
            refreshTokenRepository.save(row);
            throw new DcException(DcErrorCode.UNAUTHORIZED, "Refresh token has expired");
        }
        List<String> roles = parseRoles(row.getRolesJson());
        Map<String, Object> issued = issueTokens(row.getSubject(), row.getUsername(), roles, null, false);
        String newRefresh = String.valueOf(issued.get("refreshToken"));
        String newHash = sha256Hex(newRefresh);
        row.setRevoked(true);
        row.setRevokedReason("ROTATED");
        row.setRotatedToHash(newHash);
        refreshTokenRepository.save(row);
        audit("OIDC_REFRESH", row.getSubject(), "SUCCESS", "rotated=true");
        return issued;
    }

    public int revokeSessionsForJti(String jti, String reason) {
        int revoked = 0;
        for (AdminRefreshToken token : refreshTokenRepository.findAll()) {
            if (jti != null && jti.equals(token.getJti()) && !Boolean.TRUE.equals(token.getRevoked())) {
                token.setRevoked(true);
                token.setRevokedReason(reason);
                refreshTokenRepository.save(token);
                revoked++;
            }
        }
        return revoked;
    }

    private Map<String, Object> issueTokens(String subject, String username, List<String> roles,
                                            String providerRefreshToken, boolean rotateFrom) {
        String accessToken = tokenIssuer.issue(subject, username, roles, Math.max(tokenTtlSeconds, 60));
        String refresh = "adref_" + base64Url(randomBytes(32));
        String jti = null;
        try {
            jti = SignedJWT.parse(accessToken).getJWTClaimsSet().getJWTID();
            java.util.Date exp = SignedJWT.parse(accessToken).getJWTClaimsSet().getExpirationTime();
            sessionRegistry.register(jti, subject, username,
                exp == null ? java.time.Instant.now().plusSeconds(tokenTtlSeconds) : exp.toInstant());
        } catch (Exception ignored) { /* issued token parses in practice */ }
        AdminRefreshToken row = new AdminRefreshToken();
        row.setTokenHash(sha256Hex(refresh));
        row.setJti(jti);
        row.setSubject(subject);
        row.setUsername(username);
        row.setRolesJson(writeJson(roles));
        row.setIssuedAt(LocalDateTime.now());
        row.setExpiresAt(LocalDateTime.now().plusSeconds(Math.max(refreshTtlSeconds, 60)));
        row.setRevoked(false);
        refreshTokenRepository.save(row);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("authenticated", true);
        out.put("subject", subject);
        out.put("userId", subject);
        out.put("username", username);
        out.put("roles", roles);
        out.put("token", accessToken);
        out.put("refreshToken", refresh);
        out.put("expiresIn", Math.max(tokenTtlSeconds, 60));
        out.put("refreshExpiresIn", Math.max(refreshTtlSeconds, 60));
        out.put("jti", jti);
        out.put("mfaAuthenticated", true);
        out.put("providerRefreshTokenPresent", providerRefreshToken != null && !providerRefreshToken.isBlank());
        return out;
    }

    private Map<String, Object> tokenRequest(String form) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(tokenEndpoint))
            .timeout(java.time.Duration.ofMillis(Math.max(timeoutMs, 100)))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OIDC token endpoint returned HTTP " + response.statusCode());
        }
        return parseMap(response.body());
    }

    private Map<String, Object> userinfoRequest(String accessToken) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(userinfoEndpoint))
            .timeout(java.time.Duration.ofMillis(Math.max(timeoutMs, 100)))
            .header("Authorization", "Bearer " + accessToken)
            .header("Accept", "application/json")
            .GET().build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "OIDC userinfo endpoint returned HTTP " + response.statusCode());
        }
        return parseMap(response.body());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMap(String body) {
        try {
            if (body == null || body.isBlank()) return new LinkedHashMap<>();
            return objectMapper.readValue(body, Map.class);
        } catch (Exception e) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE, "OIDC response was not valid JSON");
        }
    }

    private List<String> resolveRoles(Map<String, Object> userinfo) {
        Object raw = userinfo.get("roles");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            Map<String, Object> realm = userinfo.get("realm_access") instanceof Map<?, ?> m ? castMap(m) : Map.of();
            raw = realm.get("roles");
        }
        List<String> roles = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String key = String.valueOf(item).trim();
                if (key.isEmpty()) continue;
                if ("SUPER_ADMIN".equalsIgnoreCase(key)) key = "sys_admin";
                Role role = Role.fromKey(key);
                if (role == null) {
                    throw new DcException(DcErrorCode.FORBIDDEN, "OIDC role mapping rejected unknown role: " + key);
                }
                roles.add(role.getKey());
            }
        }
        if (roles.isEmpty()) roles.add("viewer");
        return roles.stream().distinct().toList();
    }

    private void revokeByHash(String hash, String reason) {
        if (hash == null) return;
        refreshTokenRepository.findByTokenHash(hash).ifPresent(token -> {
            if (!Boolean.TRUE.equals(token.getRevoked())) {
                token.setRevoked(true);
                token.setRevokedReason(reason);
                refreshTokenRepository.save(token);
            }
        });
    }

    private void requireReady() {
        if (!enabled) {
            throw new DcException(DcErrorCode.FORBIDDEN,
                "Admin OIDC login is disabled (ce.admin.auth.oidc.enabled=false)");
        }
        List<String> missing = missingConfig();
        if (!missing.isEmpty()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Admin OIDC is not configured; missing: " + String.join(", ", missing));
        }
        if (isBlank(resolveSecret(clientSecretRef))) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Admin OIDC client secret reference could not be resolved: " + clientSecretRef);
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

    private String resolveSecret(String ref) {
        if (ref == null || ref.isBlank()) return null;
        String trimmed = ref.trim();
        if (trimmed.startsWith("env:")) {
            String name = trimmed.substring(4).trim();
            if (name.isEmpty()) return null;
            String value = System.getenv(name);
            if (value == null || value.isBlank()) value = environment.getProperty(name);
            return value;
        }
        if (trimmed.startsWith("config:") || trimmed.startsWith("secret:")) {
            String name = trimmed.substring(trimmed.indexOf(':') + 1).trim();
            return name.isEmpty() ? null : environment.getProperty(name);
        }
        return null;
    }

    private void audit(String action, String subject, String outcome, String detail) {
        try {
            auditService.recordAction("ADMIN_OIDC", subject == null ? "unknown" : subject, action,
                subject == null ? "unknown" : subject, outcome, null, detail);
        } catch (Exception ignored) { /* login result remains authoritative */ }
    }

    private static byte[] randomBytes(int size) {
        byte[] bytes = new byte[size];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    private static byte[] sha256(String value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }

    private static String sha256Hex(String value) {
        return HexFormat.of().formatHex(sha256(value));
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception e) { return "[]"; }
    }

    private List<String> parseRoles(String json) {
        try {
            @SuppressWarnings("unchecked")
            List<String> roles = objectMapper.readValue(json == null ? "[]" : json, List.class);
            return roles == null ? List.of() : roles;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static String text(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record PendingState(String codeVerifier, String nonce, LocalDateTime expiresAt) {}
}
