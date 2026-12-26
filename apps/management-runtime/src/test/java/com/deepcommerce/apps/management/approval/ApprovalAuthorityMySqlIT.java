package com.deepcommerce.apps.management.approval;

import com.deepcommerce.platform.error.DcException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Explicit -Dtest=ApprovalAuthorityMySqlIT on a disposable loopback MySQL 8 instance.
 * CE_APPROVAL_MYSQL_PORT and CE_APPROVAL_MYSQL_PASSWORD select the restricted ce_approval_it user.
 * CE_APPROVAL_SCHEMA points to Management V2__configuration_and_approval.sql from #13 (50b1b7b5).
 * Only fresh databases are created. Discard the test instance after the run.
 */
class ApprovalAuthorityMySqlIT extends ApprovalAuthorityTest {
    private static final String V2_SHA256 = "823b4c24d3afe2011cab021aa3cb846e00ce5f7bbe5f2f8d9be01fa41ed366c9";
    private JdbcTemplate sql;

    @Override
    @BeforeEach
    void setup() {
        var port = Integer.parseInt(System.getenv("CE_APPROVAL_MYSQL_PORT"));
        assertTrue(port > 0 && port <= 65535);
        var password = System.getenv("CE_APPROVAL_MYSQL_PASSWORD");
        assertTrue(password != null && !password.isBlank());
        var url = "jdbc:mysql://127.0.0.1:" + port + "/";
        var options = "?sslMode=REQUIRED&connectTimeout=3000&socketTimeout=15000&connectionTimeZone=UTC";
        var admin = new JdbcTemplate(new DriverManagerDataSource(url + options, "ce_approval_it", password));
        assertTrue(admin.queryForObject("SELECT VERSION()", String.class).startsWith("8."));
        var schema = "ce_approval_it_" + UUID.randomUUID().toString().replace("-", "");
        byte[] migration = assertDoesNotThrow(() -> Files.readAllBytes(Path.of(System.getenv("CE_APPROVAL_SCHEMA"))));
        assertEquals(V2_SHA256, HexFormat.of().formatHex(assertDoesNotThrow(() ->
                MessageDigest.getInstance("SHA-256").digest(migration))));
        admin.execute("CREATE DATABASE " + schema + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        var database = new DriverManagerDataSource(url + schema + options, "ce_approval_it", password);
        new ResourceDatabasePopulator(new ByteArrayResource(migration)).execute(database);
        sql = new JdbcTemplate(database);
        sql.update("INSERT INTO config_entries(id, config_key, version) VALUES (42, 'payment', 7)");
        initialize(database, Map.of("hibernate.hbm2ddl.auto", "validate", "hibernate.physical_naming_strategy",
                "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
    }

    @Override
    void lockDraft(long id) {
        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        assertTrue(TransactionSynchronizationManager.hasResource(sql.getDataSource()));
        assertEquals(7L, sql.queryForObject("SELECT version FROM config_entries WHERE id=? FOR UPDATE", Long.class, id));
    }

    @Test
    void concurrentSubmissionsCreateOnlyOnePendingChainAndOneStep() throws Exception {
        var barrier = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        Callable<String> request = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            try {
                return submit().getStatus();
            } catch (DcException failure) {
                return failure.getErrorCode().name();
            }
        };
        try {
            var first = pool.submit(request);
            var second = pool.submit(request);
            var results = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            assertEquals(1, Collections.frequency(results, "PENDING"));
            assertEquals(1, Collections.frequency(results, "CONFLICT"));
            assertEquals(1, sql.queryForObject("SELECT COUNT(*) FROM approval_instances", Integer.class));
            assertEquals(1, sql.queryForObject("SELECT COUNT(*) FROM approval_steps", Integer.class));
            assertEquals(1, sql.queryForObject("""
                    SELECT COUNT(*) FROM approval_instances a JOIN approval_steps s ON s.instance_id=a.id
                    WHERE a.status='PENDING' AND s.status='PENDING' AND s.step_order=0 AND s.action IS NULL
                    """, Integer.class));
        } finally {
            pool.shutdownNow();
        }
    }
}
