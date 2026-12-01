package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind.*;
import static com.deepcommerce.apps.commerce.identity.CommerceIdentitySource.TokenStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class CommerceIdentityVerifierTest {
    private static final TenantId TENANT = new TenantId("fixture-maison");
    private static final TenantId OTHER_TENANT = new TenantId("other-fixture");
    private static final String ISSUER = "https://commerce.example.invalid/fixture";
    private static RSAKey signer;

    @BeforeAll
    static void fixtureSigningKey() throws Exception {
        signer = new RSAKeyGenerator(2048).keyID("fixture-rsa").generate();
    }

    @Test
    void eachKindRequiresItsOwnVerifiedAudienceAndExplicitTenant() throws Exception {
        var verifier = verifier(source(ACTIVE));
        String guest = jwt(List.of("ce-guest"), "guest-session", "fixture-id", Instant.now().plusSeconds(90));
        var caller = verifier.authenticate(guest, TENANT, GUEST);
        assertEquals(GUEST, caller.kind());
        assertEquals(TENANT, caller.tenant());
        assertEquals(ISSUER, caller.issuer());
        assertEquals("guest-session", caller.subject());
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(guest, TENANT, CUSTOMER));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(guest, TENANT, SERVICE));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(guest, OTHER_TENANT, GUEST));

        var customer = jwt(List.of("ce-customer"), "account", "fixture-id", Instant.now().plusSeconds(90));
        assertEquals(CUSTOMER, verifier.authenticate(customer, TENANT, CUSTOMER).kind());
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(customer, TENANT, GUEST));
        var service = jwt(List.of("ce-service"), "integration", "fixture-id", Instant.now().plusSeconds(90));
        assertEquals(SERVICE, verifier.authenticate(service, TENANT, SERVICE).kind());
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(service, TENANT, CUSTOMER));
    }

    @Test
    void rejectsAnIdentityTokenUsableAsMultipleKinds() throws Exception {
        var verifier = verifier(source(ACTIVE));
        String combined = jwt(List.of("ce-guest", "ce-service"), "ambiguous", "fixture-id", Instant.now().plusSeconds(90));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(combined, TENANT, GUEST));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(combined, TENANT, SERVICE));
    }

    @Test
    void expiredMissingOrRevokedIdentityCannotOpenASession() throws Exception {
        var valid = jwt(List.of("ce-guest"), "guest-session", "fixture-id", Instant.now().plusSeconds(90));
        var expired = jwt(List.of("ce-guest"), "guest-session", "fixture-id", Instant.now().minusSeconds(90));
        var missing = jwt(List.of("ce-guest"), "guest-session", null, Instant.now().plusSeconds(90));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier(source(ACTIVE)).authenticate(expired, TENANT, GUEST));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier(source(ACTIVE)).authenticate(missing, TENANT, GUEST));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier(source(REVOKED)).authenticate(valid, TENANT, GUEST));
        assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier(source(UNAVAILABLE)).authenticate(valid, TENANT, GUEST));
        assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier(null).authenticate(valid, TENANT, GUEST));
    }

    @Test
    void overlapBetweenDeploymentTrustBindingsIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new CommerceIdentitySource.Snapshot(List.of(binding(TENANT, GUEST, "ce-guest"),
                        binding(OTHER_TENANT, SERVICE, "ce-guest"))));
    }

    private static CommerceIdentityVerifier verifier(CommerceIdentitySource source) {
        var beans = new StaticListableBeanFactory();
        if (source != null) {
            beans.addBean("fixtureTrustSource", source);
        }
        return new CommerceIdentityVerifier(beans.getBeanProvider(CommerceIdentitySource.class), new MockEnvironment());
    }

    private static CommerceIdentitySource source(CommerceIdentitySource.TokenStatus status) {
        return new CommerceIdentitySource() {
            @Override
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(new Snapshot(List.of(binding(TENANT, GUEST, "ce-guest"),
                        binding(TENANT, CUSTOMER, "ce-customer"), binding(TENANT, SERVICE, "ce-service"),
                        binding(OTHER_TENANT, GUEST, "other-guest"))));
            }

            @Override
            public TokenStatus status(Binding binding, String tokenId) {
                assertEquals(TENANT, binding.tenant());
                assertEquals("fixture-id", tokenId);
                return status;
            }
        };
    }

    private static CommerceIdentitySource.Binding binding(TenantId tenant, CommerceIdentityVerifier.Kind kind, String audience) {
        return new CommerceIdentitySource.Binding(tenant, kind, ISSUER, audience, new JWKSet(signer));
    }

    private static String jwt(List<String> audiences, String subject, String tokenId, Instant expires) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(audiences).subject(subject)
                .jwtID(tokenId).expirationTime(Date.from(expires)).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(signer));
        return "Bearer " + jwt.serialize();
    }

    private static void assertRefused(DcErrorCode reason, org.junit.jupiter.api.function.Executable action) {
        assertEquals(reason, assertThrows(DcException.class, action).getErrorCode());
    }
}
