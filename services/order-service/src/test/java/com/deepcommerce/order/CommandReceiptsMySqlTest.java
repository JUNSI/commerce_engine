package com.deepcommerce.order;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import com.deepcommerce.platform.idempotency.CommandReceipts;
import com.deepcommerce.platform.ownership.TransactionScope;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@Testcontainers
class CommandReceiptsMySqlTest {
    private static final String KEY = "018efcb1-278e-7bd8-93de-cc244184c201";
    @Container
    static final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.29");
    private Store store;

    private static TransactionScope scope(String tenant) {
        return TransactionScope.builder().tenantId(tenant).maisonId("Maison")
                .marketId("FR").sellingEntityId("Seller").build();
    }

    private static final class Store {
        final JdbcTemplate jdbc;
        final DataSourceTransactionManager manager;
        final CommandReceipts receipts;

        Store(String url, String username, String password) {
            var db = new DriverManagerDataSource(url, username, password);
            jdbc = new JdbcTemplate(db);
            manager = new DataSourceTransactionManager(db);
            receipts = new CommandReceipts(jdbc, manager);
        }

        CommandReceipts.Result create(String tenant, String actor, String operation, String payload) {
            return receipts.execute(scope(tenant), "issuer", "CUSTOMER", actor, operation, KEY,
                    CommandReceipts.digest(payload), () -> {
                        String number = UUID.randomUUID().toString().replace("-", "");
                        jdbc.update("INSERT INTO orders(order_no,channel,status,total_amount,currency) "
                                + "VALUES (?,'WEB','DRAFT',42,'EUR')", number);
                        return number;
                    });
        }

        CommandReceipts.Result create() { return create("Tenant", "alice", "CREATE_ORDER", "request"); }

        int orderCount() { return jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class); }
    }

    @BeforeEach
    void prepare() {
        store = new Store(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        new OrderMigrationGuard().migrate(Flyway.configure().dataSource(store.jdbc.getDataSource()).load());
        store.jdbc.update("DELETE FROM scoped_command_receipt");
        store.jdbc.update("DELETE FROM orders");
    }

    @Test
    void oneHundredConcurrentCommandsProduceOneOrderAndReference() throws Exception {
        var pool = Executors.newFixedThreadPool(100);
        var ready = new CountDownLatch(100);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<CommandReceipts.Result>>();
        try {
            for (int i = 0; i < 100; i++) {
                results.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(30, TimeUnit.SECONDS)) throw new AssertionError("Start barrier");
                    return store.create();
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var completed = new ArrayList<CommandReceipts.Result>();
            for (var future : results) completed.add(future.get(90, TimeUnit.SECONDS));
            assertThat(completed).filteredOn(value -> !value.replayed()).hasSize(1);
            assertThat(store.orderCount()).isOne();
            assertThat(completed).extracting(CommandReceipts.Result::reference)
                    .containsOnly(store.jdbc.queryForObject("SELECT order_no FROM orders", String.class));
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void conflictsAndIndependentKeys() {
        var first = store.create();
        assertThatExceptionOfType(DcException.class)
                .isThrownBy(() -> store.create("Tenant", "alice", "CREATE_ORDER", "changed"))
                .extracting(DcException::getErrorCode).isEqualTo(DcErrorCode.CONFLICT);
        assertThat(store.create("tenant", "alice", "CREATE_ORDER", "request").replayed()).isFalse();
        assertThat(store.create("Tenant", "Alice", "CREATE_ORDER", "request").replayed()).isFalse();
        assertThat(store.create("Tenant", "alice", "OTHER", "request").replayed()).isFalse();
        assertThat(store.create()).isEqualTo(new CommandReceipts.Result(first.reference(), true));
        assertThat(store.orderCount()).isEqualTo(4);
    }

    @Test
    void unknownAndPendingNeverExecuteAgain() {
        store.create();
        for (String state : new String[]{"UNKNOWN", "PENDING"}) {
            store.jdbc.update("UPDATE scoped_command_receipt SET state=?, result_ref=NULL", state);
            assertThatThrownBy(store::create).isInstanceOf(DcException.class);
            assertThat(store.jdbc.queryForObject("SELECT state FROM scoped_command_receipt", String.class)).isEqualTo(state);
            assertThat(store.orderCount()).isOne();
        }
    }

    @Test
    void callerRollbackRevertsBothWrites() {
        new TransactionTemplate(store.manager).executeWithoutResult(status -> {
            store.create();
            status.setRollbackOnly();
        });
        assertThat(store.orderCount()).isZero();
        assertThat(store.jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isZero();
        assertThat(store.create().replayed()).isFalse();
    }

    @Test
    void rejectsMissingOrLegacyKeyBeforeMutation() {
        for (var key : new String[]{null, "", "bad", UUID.randomUUID().toString()}) {
            assertThatThrownBy(() -> store.receipts.execute(scope("Tenant"), "issuer", "CUSTOMER", "alice",
                    "CREATE_ORDER", key, CommandReceipts.digest("request"), () -> fail("Unexpected execution")))
                    .isInstanceOf(DcException.class);
        }
        assertThat(store.jdbc.queryForObject("SELECT COUNT(*) FROM scoped_command_receipt", Integer.class)).isZero();
    }

    @Test
    void childStopsAfterCommitBeforeResponding() throws Exception {
        var launch = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                CommandReceiptsMySqlTest.class.getName(), "commit-without-response");
        launch.environment().put("RECEIPT_TEST_URL", mysql.getJdbcUrl());
        launch.environment().put("RECEIPT_TEST_USER", mysql.getUsername());
        launch.environment().put("RECEIPT_TEST_PASSWORD", mysql.getPassword());
        var child = launch.inheritIO().start();
        try {
            assertThat(child.waitFor(60, TimeUnit.SECONDS)).isTrue();
            assertThat(child.exitValue()).isEqualTo(57);
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
        String original = store.jdbc.queryForObject("SELECT order_no FROM orders", String.class);
        assertThat(store.create()).isEqualTo(new CommandReceipts.Result(original, true));
        assertThat(store.orderCount()).isOne();
    }

    public static void main(String[] args) {
        if (args.length != 1 || !"commit-without-response".equals(args[0])) throw new IllegalArgumentException();
        var child = new Store(System.getenv("RECEIPT_TEST_URL"), System.getenv("RECEIPT_TEST_USER"),
                System.getenv("RECEIPT_TEST_PASSWORD"));
        if (child.create().replayed()) throw new AssertionError("Expected a new order");
        Runtime.getRuntime().halt(57);
    }
}
