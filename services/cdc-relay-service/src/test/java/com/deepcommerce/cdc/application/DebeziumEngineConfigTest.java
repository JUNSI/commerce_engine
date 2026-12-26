package com.deepcommerce.cdc.application;

import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.debezium.engine.DebeziumEngine;
import io.debezium.engine.RecordChangeEvent;
import org.apache.kafka.connect.source.SourceRecord;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DebeziumEngineConfigTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void startsOneWorkerAndInterruptsItEvenOnCloseFailure(boolean closeFails) throws Exception {
        DebeziumEngine<RecordChangeEvent<SourceRecord>> connector = mock(DebeziumEngine.class);
        var started = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        doAnswer(call -> {
            started.countDown();
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
            } catch (InterruptedException expected) {
                stopped.countDown();
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(connector).run();
        if (closeFails) {
            doThrow(new IOException("connector close failed")).when(connector).close();
        }
        var config = new DebeziumEngineConfig(mock(OrderChangeHandler.class)) {
            @Override
            DebeziumEngine<RecordChangeEvent<SourceRecord>> buildEngine(Properties props) {
                assertThat(props.getProperty("database.include.list")).isEqualTo("source_db");
                assertThat(props.getProperty("table.include.list")).isEqualTo("source_db.orders");
                assertThat(props.getProperty("decimal.handling.mode")).isEqualTo("string");
                return connector;
            }
        };
        ReflectionTestUtils.setField(config, "mysqlHost", "localhost");
        ReflectionTestUtils.setField(config, "mysqlPort", 3306);
        ReflectionTestUtils.setField(config, "mysqlDatabase", "source_db");
        ReflectionTestUtils.setField(config, "mysqlUser", "test");
        ReflectionTestUtils.setField(config, "mysqlPassword", "");
        config.stop();
        try {
            config.start();
            config.start();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            config.stop();
        }
        config.stop();
        assertThat(stopped.await(5, TimeUnit.SECONDS)).isTrue();
        verify(connector).run();
        verify(connector).close();
    }
}
