package com.deepcommerce.apps.commerce.projection;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;

/** Keep the authorization target unambiguous regardless of the application's Jackson coercion settings. */
record OrderSearchRequest(TransactionScope scope, Kind kind, String orderNo) {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    static String bearer(HttpServletRequest request) {
        var headers = request.getHeaders("Authorization");
        if (!headers.hasMoreElements()) return null;
        String header = headers.nextElement();
        return !headers.hasMoreElements() && validBearer(header) ? header : null;
    }

    static boolean validBearer(String header) {
        return header != null && header.length() > 7 && header.length() <= 16_384
                && header.regionMatches(true, 0, "Bearer ", 0, 7)
                && header.substring(7).chars().allMatch(c -> c > 32 && c < 127 && c != ',');
    }

    static boolean validScope(TransactionScope scope) {
        return scope != null && ScopeIdentifier.isTenant(scope.getTenantId())
                && ScopeIdentifier.isExact(scope.getMaisonId()) && ScopeIdentifier.isExact(scope.getMarketId())
                && ScopeIdentifier.isExact(scope.getSellingEntityId());
    }

    static OrderSearchRequest parse(byte[] body, boolean lookup) throws IOException {
        JsonNode target = JSON.readTree(body);
        if (target == null || !target.isObject() || target.size() != (lookup ? 6 : 4)) {
            throw new IllegalArgumentException();
        }
        var scope = TransactionScope.builder().tenantId(field(target, "tenant")).maisonId(field(target, "maison"))
                .marketId(field(target, "market")).sellingEntityId(field(target, "sellingEntity")).build();
        if (!validScope(scope)) throw new IllegalArgumentException();
        return lookup ? new OrderSearchRequest(scope, Kind.valueOf(field(target, "kind")), field(target, "orderNo"))
                : new OrderSearchRequest(scope, null, null);
    }

    private static String field(JsonNode target, String key) {
        String value = target.path(key).textValue();
        if (!ScopeIdentifier.isExact(value)) throw new IllegalArgumentException();
        return value;
    }
}
