package com.deepcommerce.apps.commerce.acceptance;

import com.deepcommerce.apps.commerce.CommerceRuntimeFixture;
import java.math.BigDecimal;
import java.math.RoundingMode;

import com.deepcommerce.apps.commerce.identity.CommerceIdentitySource;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.*;
import com.deepcommerce.apps.commerce.ownership.CommerceOwnershipOperations;
import com.deepcommerce.apps.commerce.ownership.SellingScopeAssignments;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.*;


abstract class QuoteFixture extends CommerceRuntimeFixture {
    private static final String ISSUER = "https://issuer.example.invalid";
    static final TransactionScope SCOPE = TransactionScope.builder().tenantId("Tenant-A")
            .maisonId("Maison").marketId("FR").sellingEntityId("Seller").build();

    @TestConfiguration
    static class Trust {
        @Bean RSAKey signer() throws Exception { return new RSAKeyGenerator(2048).keyID("fixture").generate(); }

        @Bean SellingScopeAssignments assignments() {
            return () -> Optional.of(new SellingScopeAssignments.Snapshot(Set.of(SCOPE)));
        }

        @Bean CommerceIdentitySource trustSource(RSAKey signer) {
            return new CommerceIdentitySource() {
                public Optional<Snapshot> activeSnapshot() {
                    var reads = Set.of(new ReadGrant("René", ReadOperation.ORDER_READ, SCOPE),
                            new ReadGrant("Rene", ReadOperation.ORDER_READ, SCOPE));
                    var writes = Set.of(new WriteGrant("René", WriteOperation.ORDER_WRITE, SCOPE, 91L),
                            new WriteGrant("René", WriteOperation.CART_WRITE, SCOPE, 91L),
                            new WriteGrant("Rene", WriteOperation.ORDER_WRITE, SCOPE, 92L));
                    return Optional.of(new Snapshot(List.of(new Binding(SCOPE.tenantId(), Kind.CUSTOMER, ISSUER,
                            "shop", new JWKSet(signer.toPublicJWK()), reads, writes))));
                }
                public TokenStatus status(Binding binding, String token, String subject) { return TokenStatus.ACTIVE; }
            };
        }
    }

    @Autowired RSAKey signer;
    @Autowired CommerceIdentityVerifier identities;
    @Autowired CommerceOwnershipOperations ownership;
    @Autowired JdbcTemplate jdbc;
    String token(String subject) throws Exception {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signer.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience("shop").subject(subject)
                        .jwtID(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(120))).build());
        jwt.sign(new RSASSASigner(signer));
        return "Bearer " + jwt.serialize();
    }


    @Autowired CheckoutQuoteStore quotes;
    WriteAccess cart;
    WriteAccess order;

    void split() throws Exception {
        var owner = token("René");
        cart = identities.authorizeWrite(owner, SCOPE.tenantId(), Kind.CUSTOMER, WriteOperation.CART_WRITE, SCOPE);
        order = identities.authorizeWrite(owner, SCOPE.tenantId(), Kind.CUSTOMER, WriteOperation.ORDER_WRITE, SCOPE);
        jdbc.update("""
                INSERT INTO carts(id,cart_no,type,customer_id,guest,master_cart_id,cart_status,currency) VALUES
                (11,'M','Master','91',0,NULL,'InPreparation','EUR'),
                (12,'C','Checkout','91',0,'M','InPreparation','EUR')
                """);
        ownership.saveNewCart(11, cart, SCOPE);
        ownership.saveNewCart(12, cart, SCOPE);
        jdbc.update("""
                INSERT INTO cart_items(id,cart_id,line_id,master_cart_line_id,sku_id,qty,line_status) VALUES
                (21,11,'source',NULL,'sku',2,'CheckedOut'),(22,12,'child','source','sku',2,'Open')
                """);
        jdbc.update("""
                INSERT INTO checkout_cart_lineage(checkout_line_id,checkout_cart_id,master_line_id,master_cart_id,
                    tenant_id,maison_id,market_id,selling_entity_id,quantity)
                VALUES (22,12,21,11,'Tenant-A','Maison','FR','Seller',2)
                """);
    }

    QuoteSnapshot fixture(Instant expiry) {
        var line = new QuoteSnapshot.Line(22, 0, "sku", 2, new BigDecimal("4000000000000000.03"), List.of());
        return new QuoteSnapshot(12, 0, "EUR", "test-only", "v1", RoundingMode.HALF_EVEN, expiry,
                List.of(line), List.of(new QuoteSnapshot.Adjustment("shipping", new BigDecimal("0.17"))));
    }

    UUID capture() {
        return quotes.capture(cart, fixture(Instant.now().plusSeconds(300)));
    }

}
