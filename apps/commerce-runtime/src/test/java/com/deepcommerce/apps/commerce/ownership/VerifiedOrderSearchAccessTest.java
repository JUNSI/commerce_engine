package com.deepcommerce.apps.commerce.ownership;

import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

import java.time.Instant;
import java.util.*;

import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind.*;
import static com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation.*;
import static org.junit.jupiter.api.Assertions.*;

class VerifiedOrderSearchAccessTest {
    private static final String ISSUER = "https://fixture.example.invalid";
    private static final TransactionScope SCOPE = scope("Maison-A");
    private static RSAKey key;
    private JdbcTemplate db;
    private VerifiedOrderSearchAccess access;

    private static TransactionScope scope(String maison) {
        return TransactionScope.builder().tenantId("A").maisonId(maison).marketId("CN").sellingEntityId("Seller").build();
    }

    @BeforeAll static void signer() throws Exception {
        key = new RSAKeyGenerator(2048).keyID("test").generate();
    }

    @BeforeEach void setup() {
        db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        db.execute("CREATE TABLE orders(id BIGINT, version BIGINT, order_no VARCHAR, status VARCHAR, channel VARCHAR, is_deleted BOOLEAN)");
        db.execute("CREATE TABLE order_ownership(order_id BIGINT, order_no VARCHAR, tenant_id VARCHAR, maison_id VARCHAR, market_id VARCHAR, selling_entity_id VARCHAR, principal_key VARBINARY(32))");
        var beans = new StaticListableBeanFactory();
        beans.addBean("source", new CommerceIdentitySource() {
            public Optional<Snapshot> activeSnapshot() {
                return Optional.of(new Snapshot(List.of(CUSTOMER, GUEST, SERVICE).stream().map(kind ->
                        new Binding(SCOPE.tenantId(), kind, ISSUER, kind.name(), new JWKSet(key),
                                Set.of(new ReadGrant("reader", ORDER_READ, SCOPE),
                                        new ReadGrant("other", ORDER_READ, SCOPE),
                                        new ReadGrant("cart", CART_READ, SCOPE)))).toList()));
            }

            public TokenStatus status(Binding binding, String bearer, String subject) { return TokenStatus.ACTIVE; }
        });
        access = new VerifiedOrderSearchAccess(new CommerceIdentityVerifier(
                beans.getBeanProvider(CommerceIdentitySource.class), new MockEnvironment()), db);
    }

    private String token(CommerceIdentityVerifier.Kind kind, String subject) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(kind.name()).subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(90))).jwtID("test").build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims);
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }

    private void insert(long id, String tenant, String maison, byte[] principal) {
        db.update("INSERT INTO orders VALUES (?, 3, 'SAME', 'PAID', 'WEB', false)", id);
        db.update("INSERT INTO order_ownership VALUES (?, 'SAME', ?, ?, 'CN', 'Seller', ?)", id, tenant, maison, principal);
    }

    @Test void exactKindIssuerAndSubjectApplyBeforeResolvingSameNumber() throws Exception {
        insert(1, "B", "Maison-A", PrincipalKey.digest(CUSTOMER, ISSUER, "reader"));
        insert(2, "A", "Maison-B", PrincipalKey.digest(CUSTOMER, ISSUER, "reader"));
        insert(3, "A", "Maison-A", PrincipalKey.digest(GUEST, ISSUER, "reader"));
        insert(4, "A", "Maison-A", PrincipalKey.digest(CUSTOMER, ISSUER, "reader"));
        insert(5, "A", "Maison-A", PrincipalKey.digest(CUSTOMER, ISSUER + "/other", "reader"));
        var selection = access.authorize(token(CUSTOMER, "reader"), CUSTOMER, SCOPE, "SAME");
        assertEquals(4, selection.current().orderId());
        assertEquals(3, access.authorize(token(GUEST, "reader"), GUEST, SCOPE, "SAME").current().orderId());
        assertEquals(DcErrorCode.NOT_FOUND, assertThrows(DcException.class,
                () -> access.authorize(token(CUSTOMER, "other"), CUSTOMER, SCOPE, "SAME").current()).getErrorCode());
        db.update("UPDATE order_ownership SET principal_key=NULL WHERE order_id=4");
        assertEquals(DcErrorCode.NOT_FOUND, assertThrows(DcException.class, selection::current).getErrorCode());
    }

    @Test void serviceCannotMixScopesUseCartAccessOrReadAmbiguousOrders() throws Exception {
        insert(1, "A", "Maison-A", null);
        var token = token(SERVICE, "reader");
        var selection = access.authorize(token, SERVICE, SCOPE, "SAME");
        assertEquals(1, selection.current().orderId());
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class,
                () -> access.authorize(token, SERVICE, scope("Maison-B"), "SAME")).getErrorCode());
        assertEquals(DcErrorCode.FORBIDDEN, assertThrows(DcException.class,
                () -> access.authorize(token(SERVICE, "cart"), SERVICE, SCOPE, "SAME")).getErrorCode());
        assertEquals(DcErrorCode.UNAUTHORIZED, assertThrows(DcException.class,
                () -> access.authorize(token, CUSTOMER, SCOPE, "SAME")).getErrorCode());
        insert(2, "A", "Maison-A", null);
        assertThrows(DcException.class, selection::current);
        db.update("UPDATE orders SET is_deleted=true WHERE id=1");
        assertEquals(2, selection.current().orderId());
    }
}
