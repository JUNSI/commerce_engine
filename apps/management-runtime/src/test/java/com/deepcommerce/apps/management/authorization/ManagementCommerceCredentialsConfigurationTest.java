package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.apps.management.orders.CommerceOrderReadCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportDownloadCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportServiceCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportSubmitCredentials;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

class ManagementCommerceCredentialsConfigurationTest {
    private static final String PREFIX = "ce.management.commerce-credentials.";
    private static final String READ = PREFIX + "order-read";
    private static final String METADATA = PREFIX + "export-metadata";
    private static final String DOWNLOAD = PREFIX + "export-download";
    private static final TransactionScope OWNER = scope("tenant-a", "maison-a", "cn", "seller-a");
    private static RSAKey fixtureKey;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagementCommerceCredentialsConfiguration.class);

    @BeforeAll
    static void signWithSyntheticKey() throws Exception {
        fixtureKey = new RSAKeyGenerator(2048).keyID("synthetic-credential-fixture").generate();
    }

    @Test
    void disabledByDefaultAndDoesNotInstallSubmitCredentials() {
        runner.run(context -> assertThat(context).doesNotHaveBean(CommerceOrderReadCredentials.class)
                .doesNotHaveBean(CommerceExportServiceCredentials.class)
                .doesNotHaveBean(CommerceExportDownloadCredentials.class)
                .doesNotHaveBean(CommerceExportSubmitCredentials.class));
    }

    @Test
    void eachCapabilityResolvesOnlyItsExactScope(@TempDir Path temp) throws Exception {
        String order = token("orders", Instant.now().plusSeconds(120), null);
        String metadata = token("metadata", Instant.now().plusSeconds(120), null);
        String download = token("download", Instant.now().plusSeconds(120), null);
        runner.withPropertyValues(READ + ".enabled=true", METADATA + ".enabled=true", DOWNLOAD + ".enabled=true")
                .withPropertyValues(binding(READ, 0, Files.writeString(temp.resolve("read"), order)))
                .withPropertyValues(binding(METADATA, 0, Files.writeString(temp.resolve("metadata"), metadata)))
                .withPropertyValues(binding(DOWNLOAD, 0, Files.writeString(temp.resolve("download"), download)))
                .run(context -> {
                    var reads = context.getBean(CommerceOrderReadCredentials.class);
                    assertThat(reads.authorization(OWNER)).contains("Bearer " + order);
                    assertThat(context.getBean(CommerceExportServiceCredentials.class).authorization(OWNER))
                            .contains("Bearer " + metadata);
                    assertThat(context.getBean(CommerceExportDownloadCredentials.class).authorization(OWNER))
                            .contains("Bearer " + download);
                    assertThat(context).doesNotHaveBean(CommerceExportSubmitCredentials.class);
                    for (TransactionScope other : new TransactionScope[]{
                            scope("tenant-b", "maison-a", "cn", "seller-a"),
                            scope("tenant-a", "maison-b", "cn", "seller-a"),
                            scope("tenant-a", "maison-a", "hk", "seller-a"),
                            scope("tenant-a", "maison-a", "cn", "seller-b")}) {
                        assertThat(reads.authorization(other)).isEmpty();
                    }
                });
    }

    @Test
    void rotatesFromMountedPathAndDoesNotReuseMissingOrInvalidToken(@TempDir Path temp) throws Exception {
        String first = token("old", Instant.now().plusSeconds(120), null);
        String next = token("new", Instant.now().plusSeconds(120), null);
        Path mounted = Files.createSymbolicLink(temp.resolve("current"),
                Files.writeString(temp.resolve("first"), first + "\n"));
        runner.withPropertyValues(READ + ".enabled=true").withPropertyValues(binding(READ, 0, mounted)).run(context -> {
            var reads = context.getBean(CommerceOrderReadCredentials.class);
            assertThat(reads.authorization(OWNER)).contains("Bearer " + first);
            Path nextFile = Files.writeString(temp.resolve("next"), next + "\r\n");
            Path nextLink = Files.createSymbolicLink(temp.resolve("next-link"), nextFile);
            Files.move(nextLink, mounted, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            assertThat(reads.authorization(OWNER)).contains("Bearer " + next);

            for (String invalid : new String[]{next + "\n\n", "Bearer " + next, next + "\rX-Other: value", "x".repeat(16_385),
                    token("expired", Instant.now().minusSeconds(30), null),
                    token("future", Instant.now().plusSeconds(120), Instant.now().plusSeconds(60))}) {
                Files.writeString(nextFile, invalid);
                assertThat(reads.authorization(OWNER)).isEmpty();
            }
            Files.delete(nextFile);
            assertThat(reads.authorization(OWNER)).isEmpty();
        });
    }

    @Test
    void invalidBindingsMakeOnlyTheirWholeCapabilityUnavailable(@TempDir Path temp) throws Exception {
        String jwt = token("fixture", Instant.now().plusSeconds(120), null);
        Path file = Files.writeString(temp.resolve("valid"), jwt);
        var base = runner.withPropertyValues(READ + ".enabled=true", METADATA + ".enabled=true")
                .withPropertyValues(binding(READ, 0, file)).withPropertyValues(binding(METADATA, 0, file));
        for (var configured : new ApplicationContextRunner[]{base.withPropertyValues(binding(READ, 1, file)),
                base.withPropertyValues(READ + ".bindings[0].token-file=relative.jwt"),
                base.withPropertyValues(READ + ".bindings[0].token=" + "invalid-fixture-property")}) {
            configured.run(context -> {
                assertThat(context.getBean(CommerceOrderReadCredentials.class).authorization(OWNER)).isEmpty();
                assertThat(context.getBean(CommerceExportServiceCredentials.class).authorization(OWNER)).isPresent();
            });
        }
    }

    private static String[] binding(String capability, int index, Path tokenFile) {
        String entry = capability + ".bindings[" + index + "].";
        return new String[]{entry + "tenant=tenant-a", entry + "maison=maison-a", entry + "market=cn",
                entry + "seller=seller-a", entry + "token-file=" + tokenFile};
    }

    private static String token(String audience, Instant expiry, Instant notBefore) throws Exception {
        var claims = new JWTClaimsSet.Builder().subject("synthetic-management").audience(audience)
                .expirationTime(Date.from(expiry));
        if (notBefore != null) {
            claims.notBeforeTime(Date.from(notBefore));
        }
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(fixtureKey.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(fixtureKey));
        return jwt.serialize();
    }

    private static TransactionScope scope(String tenant, String maison, String market, String seller) {
        return new TransactionScope(new TenantId(tenant), new MaisonId(maison), new MarketId(market), new SellingLegalEntityId(seller));
    }
}
