package com.deepcommerce.common.persistence.release;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import javax.sql.DataSource;

/** Called inside the owning local transaction, before locking or changing a release. */
public final class ReleaseTransaction {
    private ReleaseTransaction() {}

    public static void requireWritable(PlatformTransactionManager manager, JdbcTemplate db) {
        DataSource managed = null;
        if (manager instanceof DataSourceTransactionManager local) managed = local.getDataSource();
        else if (manager instanceof JpaTransactionManager jpa) managed = jpa.getDataSource();

        var source = db.getDataSource();
        if (source instanceof TransactionAwareDataSourceProxy proxy) source = proxy.getTargetDataSource();
        // Synchronization can bind a second pool's connection for cleanup, even with auto-commit off.
        if (managed == null || source == null
                || TransactionSynchronizationUtils.unwrapResourceIfNecessary(managed)
                    != TransactionSynchronizationUtils.unwrapResourceIfNecessary(source)
                || !TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.hasResource(source)
                || !Boolean.FALSE.equals(db.execute((ConnectionCallback<Boolean>) connection -> connection.getAutoCommit()))) {
            throw new IllegalStateException("Release requires a writable transaction on its own data source");
        }
    }
}
