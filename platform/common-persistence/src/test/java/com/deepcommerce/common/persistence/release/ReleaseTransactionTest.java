package com.deepcommerce.common.persistence.release;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReleaseTransactionTest {
    private final DataSource pool = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final DataSourceTransactionManager manager = new DataSourceTransactionManager(pool);
    private final JdbcTemplate db = new JdbcTemplate(pool);
    private final TransactionTemplate transactions = new TransactionTemplate(manager);
    private final AtomicBoolean autoCommit = new AtomicBoolean(true);

    @BeforeEach void openConnection() throws SQLException {
        when(pool.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenAnswer(call -> autoCommit.get());
        doAnswer(call -> {
            autoCommit.set(call.getArgument(0));
            return null;
        }).when(connection).setAutoCommit(anyBoolean());
    }

    @Test void writableTransactionAcceptsItsPoolAndTransactionAwareProxyOnlyUntilCompletion() throws SQLException {
        var proxy = new JdbcTemplate(new TransactionAwareDataSourceProxy(pool));
        assertThrows(IllegalStateException.class, () -> ReleaseTransaction.requireWritable(manager, db));
        transactions.executeWithoutResult(status -> {
            assertFalse(autoCommit.get());
            ReleaseTransaction.requireWritable(manager, db);
            ReleaseTransaction.requireWritable(manager, proxy);
        });
        verify(connection).commit();
        assertTrue(autoCommit.get());
        assertThrows(IllegalStateException.class, () -> ReleaseTransaction.requireWritable(manager, proxy));
    }

    @Test void readOnlyScopeCannotAuthorizeAnActivation() {
        transactions.setReadOnly(true);
        transactions.executeWithoutResult(status -> assertThrows(IllegalStateException.class,
                () -> ReleaseTransaction.requireWritable(manager, db)));
    }

    @Test void differentPoolOrUnboundJpaManagerCannotBorrowTheActiveTransaction() throws SQLException {
        var other = mock(DataSource.class);
        var jpa = mock(JpaTransactionManager.class);
        when(jpa.getDataSource()).thenReturn(other);
        transactions.executeWithoutResult(status -> {
            assertThrows(IllegalStateException.class, () -> ReleaseTransaction.requireWritable(manager, new JdbcTemplate(other)));
            assertThrows(IllegalStateException.class, () -> ReleaseTransaction.requireWritable(jpa, db));
            assertThrows(IllegalStateException.class, () -> ReleaseTransaction.requireWritable(jpa, new JdbcTemplate(other)));
        });
        verify(other, never()).getConnection();
    }

    @Test void autoCommitDespiteTransactionMetadataForcesRollback() throws SQLException {
        assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
            autoCommit.set(true);
            ReleaseTransaction.requireWritable(manager, db);
        }));
        verify(connection).rollback();
        verify(connection, never()).commit();
    }
}
