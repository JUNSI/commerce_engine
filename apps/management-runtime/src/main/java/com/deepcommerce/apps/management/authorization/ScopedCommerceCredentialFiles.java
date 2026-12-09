package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.platform.ownership.TransactionScope;
import com.nimbusds.jwt.SignedJWT;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Resolves the current token for one exact scope. Commerce verifies the token and its service grant. */
final class ScopedCommerceCredentialFiles {
    private static final String BEARER = "Bearer ";
    private static final int MAX_TOKEN_BYTES = 16_384 - BEARER.length();
    private static final Pattern COMPACT_JWT = Pattern.compile("[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+\\.[a-zA-Z0-9_-]+");

    private final Map<TransactionScope, Path> files;

    ScopedCommerceCredentialFiles(Map<TransactionScope, Path> files) {
        this.files = Map.copyOf(files);
    }

    Optional<String> authorization(TransactionScope scope) {
        Path file = scope == null ? null : files.get(scope);
        try {
            if (file == null || !Files.isRegularFile(file)) {
                return Optional.empty();
            }
            try (var input = Files.newInputStream(file)) {
                byte[] bytes = input.readNBytes(MAX_TOKEN_BYTES + 3);
                int length = bytes.length;
                if (length > 0 && bytes[length - 1] == '\n') {
                    length--;
                    if (length > 0 && bytes[length - 1] == '\r') {
                        length--;
                    }
                }
                if (length > MAX_TOKEN_BYTES) {
                    return Optional.empty();
                }
                String token = new String(bytes, 0, length, StandardCharsets.US_ASCII);
                if (!COMPACT_JWT.matcher(token).matches()) {
                    return Optional.empty();
                }
                var claims = SignedJWT.parse(token).getJWTClaimsSet();
                Instant now = Instant.now();
                var expiry = claims.getExpirationTime();
                var start = claims.getNotBeforeTime();
                if (expiry != null && expiry.toInstant().isAfter(now)
                        && (start == null || !start.toInstant().isAfter(now))) {
                    return Optional.of(BEARER + token);
                }
            }
        } catch (IOException | ParseException | SecurityException unavailable) {
            // Token contents and file errors must not reach logs or the HTTP response.
        }
        return Optional.empty();
    }
}
