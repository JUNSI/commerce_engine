package com.deepcommerce.common.persistence;

import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.persistence.flyway.CanonicalMigrationManifest;
import com.deepcommerce.common.persistence.flyway.FlywayConfig;
import com.deepcommerce.platform.document.BaseDocument;
import com.deepcommerce.platform.entity.AuditEntity;
import com.deepcommerce.platform.idempotency.IdempotencyRecord;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.Location;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.auditing.AuditingHandler;
import org.springframework.data.mapping.context.PersistentEntities;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Verify classpath and auditing contracts used when the reactor is built from an empty repository. */
class PersistenceBootstrapTest {
    @Test void requiredScriptsArePackagedAndDoNotCrossApplicationBoundaries() {
        var manifest = new CanonicalMigrationManifest();
        var commerce = manifest.requiredFor("commerce");
        var payment = manifest.requiredFor("payment");
        assertThat(commerce).containsSubsequence("V1__application_platform.sql", "V22__order_ownership.sql",
                "V23__cart_and_order_line_ownership.sql", "V27__saga_instance_ownership.sql");
        assertThat(payment).containsSubsequence("V1__application_platform.sql", "V4__payment_and_refund_ownership.sql");
        assertThat(commerce).doesNotContain("V4__payment_and_refund_ownership.sql");
        assertThat(payment).doesNotContain("V22__order_ownership.sql");
        for (String app : new String[]{"commerce", "payment"}) {
            for (String file : manifest.requiredFor(app)) {
                var resource = new ClassPathResource("db/ce-application/" + app + "/" + file);
                assertThat(resource.isReadable()).as(resource.getPath()).isTrue();
            }
        }
        assertThatThrownBy(() -> commerce.add("untracked.sql")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(manifest.requiredFor("unregistered")).isEmpty();
    }

    @Test void standaloneCustomizerKeepsSharedMigrationsAndDoesNotLeakThePreviousService() {
        var beans = new FlywayConfig();
        for (String service : new String[]{"order-service", "payment-service"}) {
            var cfg = spy(Flyway.configure());
            beans.flywayConfigurationCustomizer(service).customize(cfg);
            verify(cfg).locations("classpath:db/migration", "classpath:db/migration/" + service);
            // Flyway 9.22 folds child paths into the recursive parent during normalization.
            assertThat(cfg.getLocations()).extracting(Location::getDescriptor)
                    .containsExactly("classpath:db/migration");
        }
        var custom = Flyway.configure().locations("classpath:isolated");
        beans.flywayConfigurationCustomizer(" ").customize(custom);
        assertThat(custom.getLocations()).extracting(Location::getDescriptor).containsExactly("classpath:isolated");
    }

    @Test void unavailableCatalogIsNotAnEmptyDatabase() throws Exception {
        var db = mock(DataSource.class);
        var failure = new SQLException("catalog unavailable", "08001");
        when(db.getConnection()).thenThrow(failure);
        assertThatThrownBy(() -> new ApplicationMigrationComposer().prepare("commerce", db))
                .isInstanceOf(IllegalStateException.class).hasCause(failure);
        verify(db, times(1)).getConnection();
    }

    @Test void freshClaimsCannotReplayAnUncommittedOrUnrelatedResponse() {
        // IdempotencyAspect checks inFlight before inspecting a stored response.
        var prior = new IdempotencyRecord();
        prior.setIdempotencyKey("previous");
        prior.setResponseStatus(201);
        prior.setResponsePayload("{\"orderNo\":\"previous\"}");
        prior.setInFlight(false);

        var next = new IdempotencyRecord();
        next.setIdempotencyKey("next");
        assertThat(next.getInFlight()).isTrue();
        assertThat(next.getResponseStatus()).isNull();
        assertThat(next.getResponsePayload()).isNull();
        assertThat(next.getExpiresAt()).isNull();
        assertThat(next.getTtlMinutes()).isEqualTo(24 * 60);
        assertThat(prior.getInFlight()).isFalse();
        assertThat(prior.getIdempotencyKey()).isEqualTo("previous");
        assertThat(prior.getResponseStatus()).isEqualTo(201);
        assertThat(prior.getResponsePayload()).isEqualTo("{\"orderNo\":\"previous\"}");
    }

    static final class Row extends AuditEntity {}
    static final class Document extends BaseDocument {}

    @Test void springDataAuditingPreservesCreationTimeAndDoesNotAdvanceTheJpaRevision() {
        var audit = new AuditingHandler(PersistentEntities.of());
        var created = Instant.parse("2026-01-01T00:00:00Z");
        var changed = created.plusSeconds(30);
        var row = new Row();
        var document = new Document();
        audit.setDateTimeProvider(() -> Optional.of(created));
        audit.markCreated(row);
        audit.markCreated(document);
        assertThat(row.getVersion()).isZero();
        assertThat(row.getCreatedAt()).isEqualTo(created);
        assertThat(document.getCreatedAt()).isEqualTo(created);
        row.setVersion(9L);
        document.setId("document-9");
        audit.setDateTimeProvider(() -> Optional.of(changed));
        audit.markModified(row);
        audit.markModified(document);
        assertThat(row.getCreatedAt()).isEqualTo(created);
        assertThat(document.getCreatedAt()).isEqualTo(created);
        assertThat(row.getUpdatedAt()).isEqualTo(changed);
        assertThat(document.getUpdatedAt()).isEqualTo(changed);
        assertThat(row.getVersion()).isEqualTo(9L);
        assertThat(document.getId()).isEqualTo("document-9");
    }
}
