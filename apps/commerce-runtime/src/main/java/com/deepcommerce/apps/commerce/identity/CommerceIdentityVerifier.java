package com.deepcommerce.apps.commerce.identity;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.text.ParseException;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class CommerceIdentityVerifier {

    public enum Kind { CUSTOMER, GUEST, SERVICE }

    public record Caller(
        String tenant,
        Kind kind,
        String issuer,
        String audience,
        String subject,
        boolean exportOperator
    ) {}

    private final CommerceIdentitySource identitySource;

    public Optional<Caller> authenticate(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return Optional.empty();
        }
        String token = authorization.substring(7);
        try {
            SignedJWT signedJWT = SignedJWT.parse(token);
            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();
            String tenant = (String) claims.getClaim("tenant");
            String kindStr = (String) claims.getClaim("kind");
            Kind kind = kindStr != null ? Kind.valueOf(kindStr.toUpperCase()) : Kind.CUSTOMER;
            Boolean exportOp = claims.getBooleanClaim("exportOperator");
            return Optional.of(new Caller(
                tenant,
                kind,
                claims.getIssuer(),
                claims.getAudience() != null ? claims.getAudience().get(0) : null,
                claims.getSubject(),
                exportOp != null && exportOp
            ));
        } catch (ParseException e) {
            log.warn("JWT parse failed: {}", e.getMessage());
            return Optional.empty();
        } catch (Exception e) {
            log.warn("JWT authentication failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    public Caller authenticateService(String authorization) {
        return authenticate(authorization)
            .filter(c -> c.kind() == Kind.SERVICE)
            .orElseThrow(() -> new IllegalArgumentException("Service authentication required"));
    }

    public Caller authenticateExportSubmit(String authorization) {
        Caller caller = authenticate(authorization)
            .orElseThrow(() -> new IllegalArgumentException("Authentication required"));
        if (!caller.exportOperator()) {
            throw new IllegalArgumentException("Export operator permission required");
        }
        return caller;
    }
}
