package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource.WriteGrant;
import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation.*;
import java.util.Set;
import com.deepcommerce.platform.ownership.TransactionScope;
import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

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
    void commerceGrantsRequireTheSameExactScopeAsOrderProjection() {
        String max = "𠀀".repeat(64);
        var valid = TransactionScope.builder().tenantId(max).maisonId(max).marketId(max).sellingEntityId(max).build();
        assertEquals(valid, new CommerceIdentitySource.ReadGrant("reader", ORDER_READ, valid).scope());
        for (String invalid : new String[]{"default", "*", "T*B", max + "x", "x".repeat(65), "\uD800"}) {
            assertThrows(IllegalArgumentException.class, () -> TransactionScope.builder()
                    .tenantId(invalid).maisonId("M").marketId("CN").sellingEntityId("S").build());
        }
    }

    @Test
    void eachKindRequiresItsOwnVerifiedAudienceAndExplicitTenant() throws Exception {
        var verifier = verifier(source(ACTIVE));
        String guest = jwt(List.of("ce-guest"), "guest-session", "fixture-id", Instant.now().plusSeconds(90));
        var caller = verifier.authenticate(guest, TENANT, GUEST);
        assertEquals(GUEST, caller.kind());
        assertEquals(TENANT, caller.tenantId());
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

    @Test
    void configuredSourceRequiresSignedBearerBeforeItsOnlineCall(@TempDir Path temp) throws Exception {
        record Reply(int status, String body) {}
        String subject = "fixture-guest";
        String valid = jwt(List.of("ce-guest"), subject, "fixture-id", Instant.now().plusSeconds(90));
        String invalidAudience = jwt(List.of("ce-service"), subject, "fixture-id", Instant.now().plusSeconds(90));
        var received = new AtomicReference<String>();
        var calls = new AtomicInteger();
        var redirects = new AtomicInteger();
        var reply = new AtomicReference<>(new Reply(200, "{\"active\":true,\"sub\":\"fixture-guest\"}"));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/auth/verify", exchange -> {
            calls.incrementAndGet();
            received.set(exchange.getRequestHeaders().getFirst("Authorization"));
            var current = reply.get();
            byte[] data = current.body().getBytes(StandardCharsets.UTF_8);
            if (current.status() == 302) {
                exchange.getResponseHeaders().set("Location", "/unexpected");
            }
            try (exchange) {
                exchange.sendResponseHeaders(current.status(), data.length);
                exchange.getResponseBody().write(data);
            }
        });
        server.createContext("/unexpected", exchange -> {
            redirects.incrementAndGet();
            exchange.close();
        });
        server.start();
        try {
            var environment = new MockEnvironment();
            environment.setActiveProfiles("test");
            var endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/auth/verify";
            var authority = new CommerceIdentityConfiguration.Authority(TENANT.value(), GUEST,
                    ISSUER, "ce-guest", publicKeys(temp), endpoint, List.of(),
                    List.of(new CommerceIdentityConfiguration.Write(subject, CART_WRITE, "A", "CN", "seller1", null)));
            var source = new ConfiguredCommerceIdentitySource(List.of(authority), environment, new ObjectMapper());
            var verifier = verifier(source, environment);
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(invalidAudience, TENANT, GUEST));
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(valid, OTHER_TENANT, GUEST));
            assertEquals(0, calls.get());
            assertEquals(subject, verifier.authenticate(valid, TENANT, GUEST).subject());
            assertTrue(valid.equals(received.get()), "Only the verified authorization should be forwarded");

            var target = scope("A", "CN", "seller1");
            var guestAccess = verifier.authorizeWrite(valid, TENANT, GUEST, CART_WRITE, target);
            assertTrue(guestAccess.customerId().isEmpty());
            assertEquals(subject, guestAccess.caller().subject());
            reply.set(new Reply(200, "{\"active\":true,\"sub\":\"unexpected-subject\"}"));
            assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier.authenticate(valid, TENANT, GUEST));
            reply.set(new Reply(401, "{\"active\":false,\"error\":\"TOKEN_REVOKED\"}"));
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(valid, TENANT, GUEST));
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authorizeWrite(valid, TENANT, GUEST, CART_WRITE, target));
            reply.set(new Reply(401, "{\"active\":false,\"error\":\"IDENTITY_UNAVAILABLE\"}"));
            assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier.authenticate(valid, TENANT, GUEST));
            assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier.authorizeWrite(valid, TENANT, GUEST, CART_WRITE, target));
            reply.set(new Reply(302, "{}"));
            assertRefused(DcErrorCode.INTERNAL_ERROR, () -> verifier.authenticate(valid, TENANT, GUEST));
            assertEquals(0, redirects.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void productionRoleOnlyEnablesExplicitHttpsAuthorities(@TempDir Path temp) throws Exception {
        var runner = new ApplicationContextRunner().withUserConfiguration(CommerceIdentityConfiguration.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withPropertyValues("ce.identity.commerce.authorities[0].tenant=" + TENANT.value(),
                        "ce.identity.commerce.authorities[0].kind=GUEST",
                        "ce.identity.commerce.authorities[0].issuer=" + ISSUER,
                        "ce.identity.commerce.authorities[0].audience=ce-guest",
                        "ce.identity.commerce.authorities[0].public-jwks-file=" + publicKeys(temp));
        var api = runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("commerce-api"));
        api.run(context -> assertTrue(context.getBeansOfType(CommerceIdentitySource.class).isEmpty()));
        api.withPropertyValues("ce.identity.commerce.enabled=true",
                        "ce.identity.commerce.authorities[0].verifier-url=https://auth.example.invalid/auth/verify",
                        "ce.identity.commerce.authorities[0].reads[0].subject=reader",
                        "ce.identity.commerce.authorities[0].reads[0].operation=CART_READ",
                        "ce.identity.commerce.authorities[0].reads[0].maison=A",
                        "ce.identity.commerce.authorities[0].reads[0].market=CN",
                        "ce.identity.commerce.authorities[0].reads[0].selling-entity=seller1")
                .run(context -> assertEquals(Set.of(new CommerceIdentitySource.ReadGrant("reader", CART_READ,
                        scope("A", "CN", "seller1"))), context.getBean(CommerceIdentitySource.class)
                        .activeSnapshot().orElseThrow().bindings().get(0).reads()));
        api.withPropertyValues("ce.identity.commerce.enabled=true",
                        "ce.identity.commerce.authorities[0].kind=CUSTOMER",
                        "ce.identity.commerce.authorities[0].verifier-url=https://auth.example.invalid/auth/verify",
                        "ce.identity.commerce.authorities[0].writes[0].subject=writer",
                        "ce.identity.commerce.authorities[0].writes[0].operation=ORDER_WRITE",
                        "ce.identity.commerce.authorities[0].writes[0].maison=A",
                        "ce.identity.commerce.authorities[0].writes[0].market=CN",
                        "ce.identity.commerce.authorities[0].writes[0].selling-entity=seller1",
                        "ce.identity.commerce.authorities[0].writes[0].customer-id=42")
                .run(context -> assertEquals(Set.of(new WriteGrant("writer", ORDER_WRITE,
                        scope("A", "CN", "seller1"), 42L)), context.getBean(CommerceIdentitySource.class)
                        .activeSnapshot().orElseThrow().bindings().get(0).writes()));
        var privateJwks = Files.writeString(temp.resolve("fixture-private-jwks.json"), new JWKSet(signer).toString(false));
        api.withPropertyValues("ce.identity.commerce.enabled=true",
                        "ce.identity.commerce.authorities[0].verifier-url=https://auth.example.invalid/auth/verify",
                        "ce.identity.commerce.authorities[0].public-jwks-file=" + privateJwks)
                .run(context -> assertNotNull(context.getStartupFailure()));
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("commerce-api", "test"))
                .withPropertyValues("ce.identity.commerce.enabled=true",
                        "ce.identity.commerce.authorities[0].verifier-url=http://127.0.0.1:1/auth/verify")
                .run(context -> assertNotNull(context.getStartupFailure()));
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("commerce-worker"))
                .withPropertyValues("ce.identity.commerce.enabled=true")
                .run(context -> assertTrue(context.getBeansOfType(CommerceIdentitySource.class).isEmpty()));
    }

    @Test
    void exactTuplesNeverFormACartesianProductAndPersonalReadsRequireTheVerifiedOwner() throws Exception {
        var first = scope("A", "CN", "seller1");
        var second = scope("B", "FR", "seller2");
        for (var kind : List.of(GUEST, CUSTOMER, SERVICE)) {
            var verifier = verifier(granted(kind, Set.of(
                    new CommerceIdentitySource.ReadGrant("reader", ORDER_READ, first),
                    new CommerceIdentitySource.ReadGrant("reader", ORDER_READ, second),
                    new CommerceIdentitySource.ReadGrant("different", CART_READ, first))));
            var token = jwt(List.of("ce-read"), "reader", "id", Instant.now().plusSeconds(90));
            var access = verifier.authorize(token, TENANT, kind, ORDER_READ);
            assertEquals(TENANT.value(), access.caller().tenant());
            assertEquals(Set.of(first, second), access.scopes());
            assertThrows(UnsupportedOperationException.class, () -> access.scopes().clear());
            assertTrue(access.allows(ORDER_READ, first, kind, ISSUER, "reader"));
            assertFalse(access.allows(ORDER_READ, scope("A", "FR", "seller2"), kind, ISSUER, "reader"));
            assertFalse(access.allows(CART_READ, first, kind, ISSUER, "reader"));
            assertEquals(kind == SERVICE, access.allows(ORDER_READ, first, null, null, null));
            if (kind != SERVICE) {
                assertFalse(access.allows(ORDER_READ, first, kind, ISSUER, "different"));
                assertFalse(access.allows(ORDER_READ, first, kind, "other", "reader"));
                assertFalse(access.allows(ORDER_READ, first, SERVICE, ISSUER, "reader"));
            }
            assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorize(token, TENANT, kind, CART_READ));
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authorize(token, OTHER_TENANT, kind, ORDER_READ));
        }
    }

    @Test
    void serviceWithoutGrantsAndLegacyTenantlessCheckoutCannotReadOrWrite() throws Exception {
        var token = jwt(List.of("ce-service"), "worker", "id", Instant.now().plusSeconds(90));
        var verifier = verifier(source(ACTIVE));
        assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorize(token, TENANT, SERVICE, ORDER_READ));
        assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authenticateService(token));
    }

    @Test
    void deploymentRejectsWildcardsAndForeignTuples() {
        var tuple = scope("A", "CN", "seller1");
        assertThrows(IllegalArgumentException.class, () -> new CommerceIdentitySource.ReadGrant("*", ORDER_READ, tuple));
        assertThrows(IllegalArgumentException.class, () -> new CommerceIdentitySource.Binding(OTHER_TENANT,
                GUEST, ISSUER, "aud", new JWKSet(signer),
                Set.of(new CommerceIdentitySource.ReadGrant("reader", ORDER_READ, tuple))));
    }

    @Test
    void wrongSignatureIssuerAndAmbiguousAuthorizationAreDenied() throws Exception {
        var verifier = verifier(source(ACTIVE));
        var valid = jwt(List.of("ce-guest"), "reader", "id", Instant.now().plusSeconds(90));
        var other = new RSAKeyGenerator(2048).keyID(signer.getKeyID()).generate();
        for (var key : List.of(other, signer)) {
            var claims = new JWTClaimsSet.Builder().issuer(key == other ? ISSUER : "https://other.invalid")
                    .audience("ce-guest").subject("reader").jwtID("id")
                    .expirationTime(Date.from(Instant.now().plusSeconds(90))).build();
            var forged = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
            forged.sign(new RSASSASigner(key));
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate("Bearer " + forged.serialize(), TENANT, GUEST));
        }
        for (var invalid : List.of(valid + "," + valid, valid + " ", valid.substring(7),
                jwt(List.of("ce-guest", "unrelated"), "reader", "id", Instant.now().plusSeconds(90)))) {
            assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authenticate(invalid, TENANT, GUEST));
        }
    }

    @Test
    void writesPinTheVerifiedCustomerOperationAndWholeTupleAndIgnoreTokenCustomerClaims() throws Exception {
        var first = scope("A", "CN", "seller1");
        var second = scope("B", "FR", "seller2");
        var binding = writeBinding(CUSTOMER, "checkout", Set.of(
                new WriteGrant("writer", ORDER_WRITE, first, 42L),
                new WriteGrant("writer", ORDER_WRITE, second, 42L),
                new WriteGrant("other", CART_WRITE, first, 91L)));
        var verifier = verifier(withBinding(binding));
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience("checkout").subject("writer")
                .claim("customerId", 91L).claim("tenant", "foreign").claim("roles", List.of("ADMIN"))
                .jwtID("id").expirationTime(Date.from(Instant.now().plusSeconds(90))).build();
        var signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(), claims);
        signed.sign(new RSASSASigner(signer));
        var token = "Bearer " + signed.serialize();
        var proof = verifier.authorizeWrite(token, TENANT, CUSTOMER, ORDER_WRITE, first);
        assertEquals(42L, proof.customerId().orElseThrow());
        assertEquals(TENANT, proof.caller().tenantId());
        assertEquals(first, proof.scope());
        proof.require(ORDER_WRITE, first);
        assertRefused(DcErrorCode.FORBIDDEN, () -> proof.require(ORDER_WRITE, second));
        assertRefused(DcErrorCode.FORBIDDEN, () -> proof.require(CART_WRITE, first));
        assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorize(token, TENANT, CUSTOMER, ORDER_READ));
        assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorizeWrite(token, TENANT, CUSTOMER, CART_WRITE, first));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authorizeWrite(token, TENANT, SERVICE, ORDER_WRITE, first));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> verifier.authorizeWrite(token, OTHER_TENANT, CUSTOMER, ORDER_WRITE, first));
        for (var denied : List.of(scope("A", "FR", "seller2"), scope("a", "CN", "seller1"),
                scope("Á", "CN", "seller1"), scope("A", "CN", "seller2"))) {
            assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorizeWrite(token, TENANT, CUSTOMER, ORDER_WRITE, denied));
        }
    }

    @Test
    void readAloneCannotWriteAndServiceWritesNeverAcquireCustomerIdentity() throws Exception {
        var target = scope("A", "CN", "seller1");
        var token = jwt(List.of("ce-read"), "worker", "id", Instant.now().plusSeconds(90));
        var readOnly = verifier(granted(SERVICE, Set.of(new CommerceIdentitySource.ReadGrant("worker", CART_READ, target))));
        assertRefused(DcErrorCode.FORBIDDEN, () -> readOnly.authorizeWrite(token, TENANT, SERVICE, CART_WRITE, target));
        var service = verifier(withBinding(writeBinding(SERVICE, "ce-read",
                Set.of(new WriteGrant("worker", CART_WRITE, target, null)))));
        assertTrue(service.authorizeWrite(token, TENANT, SERVICE, CART_WRITE, target).customerId().isEmpty());
        assertRefused(DcErrorCode.FORBIDDEN, () -> service.authorizeWrite(token, TENANT, SERVICE, ORDER_WRITE, target));
    }

    @Test
    void missingAmbiguousAndForeignCustomerBindingsFailClosed() {
        var target = scope("A", "CN", "seller1");
        var first = new WriteGrant("writer", ORDER_WRITE, target, 42L);
        var conflict = new WriteGrant("writer", CART_WRITE, target, 99L);
        assertThrows(IllegalArgumentException.class, () -> new WriteGrant("writer", CART_WRITE, target, 0L));
        assertThrows(IllegalArgumentException.class, () -> writeBinding(CUSTOMER, "x",
                Set.of(new WriteGrant("writer", CART_WRITE, target, null))));
        for (var kind : List.of(GUEST, SERVICE)) {
            assertThrows(IllegalArgumentException.class, () -> writeBinding(kind, "x", Set.of(first)));
        }
        assertThrows(IllegalArgumentException.class, () -> new CommerceIdentitySource.Binding(OTHER_TENANT,
                CUSTOMER, ISSUER, "x", new JWKSet(signer), Set.of(), Set.of(first)));
        assertThrows(IllegalArgumentException.class, () -> new CommerceIdentitySource.Snapshot(List.of(
                writeBinding(CUSTOMER, "x", Set.of(first, conflict)))));
        assertThrows(IllegalArgumentException.class, () -> new CommerceIdentitySource.Snapshot(List.of(
                writeBinding(CUSTOMER, "x", Set.of(first)), writeBinding(CUSTOMER, "y", Set.of(conflict)))));
    }

    @Test
    void replayRequiresDedicatedActiveServiceGrantAndExactScope() throws Exception {
        var target = scope("A", "CN", "seller1");
        var token = jwt(List.of("ce-service"), "worker", "id", Instant.now().plusSeconds(90));
        var grant = new WriteGrant("worker", ORDER_SEARCH_REPLAY, target, null);
        var verifier = verifier(withBinding(writeBinding(SERVICE, "ce-service", Set.of(grant))));
        var authority = new VerifiedOrderSearchReplayAuthority(verifier);
        assertTrue(authority.allows(token, target));
        assertFalse(authority.allows(token, null));
        assertRefused(DcErrorCode.FORBIDDEN, () -> authority.allows(token, scope("B", "CN", "seller1")));
        assertRefused(DcErrorCode.FORBIDDEN, () -> verifier.authorizeWrite(token, TENANT, SERVICE, ORDER_WRITE, target));
        var writer = new VerifiedOrderSearchReplayAuthority(verifier(withBinding(writeBinding(SERVICE, "ce-service",
                Set.of(new WriteGrant("worker", ORDER_WRITE, target, null))))));
        assertRefused(DcErrorCode.FORBIDDEN, () -> writer.allows(token, target));
        assertRefused(DcErrorCode.UNAUTHORIZED, () -> new VerifiedOrderSearchReplayAuthority(verifier(source(REVOKED)))
                .allows(token, target));
        assertThrows(IllegalArgumentException.class, () -> writeBinding(GUEST, "guest", Set.of(grant)));
        assertThrows(IllegalArgumentException.class, () -> writeBinding(CUSTOMER, "customer",
                Set.of(new WriteGrant("worker", ORDER_SEARCH_REPLAY, target, 42L))));
    }

    private static CommerceIdentitySource.Binding writeBinding(CommerceIdentityVerifier.Kind kind,
                                                                String audience, Set<WriteGrant> writes) {
        return new CommerceIdentitySource.Binding(TENANT, kind, ISSUER, audience, new JWKSet(signer), Set.of(), writes);
    }

    private static TransactionScope scope(String maison, String market, String seller) {
        return TransactionScope.builder().tenantId(TENANT.value()).maisonId(maison)
                .marketId(market).sellingEntityId(seller).build();
    }

    private static CommerceIdentitySource granted(CommerceIdentityVerifier.Kind kind,
                                                   Set<CommerceIdentitySource.ReadGrant> grants) {
        return withBinding(new CommerceIdentitySource.Binding(TENANT, kind, ISSUER, "ce-read", new JWKSet(signer), grants));
    }

    private static CommerceIdentitySource withBinding(CommerceIdentitySource.Binding binding) {
        return new CommerceIdentitySource() {
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(new Snapshot(List.of(binding)));
            }

            public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
                return ACTIVE;
            }
        };
    }

    private static Path publicKeys(Path directory) throws Exception {
        return Files.writeString(directory.resolve("fixture-public-jwks.json"), new JWKSet(signer.toPublicJWK()).toString());
    }

    private static CommerceIdentityVerifier verifier(CommerceIdentitySource source) {
        return verifier(source, new MockEnvironment());
    }

    private static CommerceIdentityVerifier verifier(CommerceIdentitySource source, Environment environment) {
        var beans = new StaticListableBeanFactory();
        if (source != null) {
            beans.addBean("fixtureTrustSource", source);
        }
        return new CommerceIdentityVerifier(beans.getBeanProvider(CommerceIdentitySource.class), environment);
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
            public TokenStatus status(Binding binding, String authorization, String verifiedSubject) {
                assertEquals(TENANT, binding.tenant());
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
