package com.deepcommerce.common.persistence.flyway;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApplicationMigrationComposerTest {
    private final ApplicationMigrationManifest manifest = new ApplicationMigrationManifest();

    @Test
    void unknownOwnerFailsBeforeDatabaseAccess() {
        DataSource db = mock(DataSource.class);
        assertThrows(IllegalStateException.class,
                () -> new ApplicationMigrationComposer().prepare("../commerce", db));
        verifyNoInteractions(db);
    }

    @Test
    void failedConnectionNeverStartsMigration() throws SQLException {
        DataSource db = mock(DataSource.class);
        SQLException failure = new SQLException("offline");
        when(db.getConnection()).thenThrow(failure);
        var exception = assertThrows(IllegalStateException.class,
                () -> new ApplicationMigrationComposer().prepare("commerce", db));
        assertSame(failure, exception.getCause());
        verify(db).getConnection();
    }

    @ParameterizedTest
    @CsvSource({
            "1,SQL,V1__application_platform.sql,true,true",
            "1,BASELINE,V1__application_platform.sql,true,false",
            "1,SQL,V1__application_platform.sql,false,false",
            "2,SQL,V1__application_platform.sql,true,false",
            "4,SQL,V4__payment_and_refund_ownership.sql,true,false",
            "1,SQL,V1__unknown.sql,true,false"
    })
    void onlySuccessfulOrderedPrefixesCanReachFlywayValidation(
            String version, String type, String script, boolean success, boolean allowed) throws SQLException {
        var connection = mock(Connection.class);
        var metadata = mock(DatabaseMetaData.class);
        when(connection.getMetaData()).thenReturn(metadata);
        when(metadata.getDatabaseProductName()).thenReturn("MySQL");
        when(connection.getCatalog()).thenReturn("fixture");
        var tables = mock(Statement.class);
        var history = mock(Statement.class);
        when(connection.createStatement()).thenReturn(tables, history);
        var names = mock(ResultSet.class);
        when(tables.executeQuery(contains("information_schema"))).thenReturn(names);
        when(names.next()).thenReturn(true, false);
        when(names.getString(1)).thenReturn("flyway_schema_history");
        var rows = mock(ResultSet.class);
        when(history.executeQuery(contains("ORDER BY installed_rank"))).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getString(1)).thenReturn(version);
        when(rows.getString(2)).thenReturn(type);
        when(rows.getString(3)).thenReturn(script);
        when(rows.getBoolean(4)).thenReturn(success);
        var scripts = manifest.scripts("payment");
        if (allowed) {
            ApplicationMigrationComposer.verifyCatalog(connection, "payment", scripts);
        } else {
            assertThrows(IllegalStateException.class,
                    () -> ApplicationMigrationComposer.verifyCatalog(connection, "payment", scripts));
        }
        verify(rows).close();
        verify(names).close();
    }
}
