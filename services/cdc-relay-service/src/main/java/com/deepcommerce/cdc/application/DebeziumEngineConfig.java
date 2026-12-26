package com.deepcommerce.cdc.application;

import io.debezium.embedded.Connect;
import io.debezium.engine.DebeziumEngine;
import io.debezium.engine.RecordChangeEvent;
import io.debezium.engine.format.ChangeEventFormat;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.connect.source.SourceRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
@Component
@RequiredArgsConstructor
public class DebeziumEngineConfig {

    private final OrderChangeHandler orderChangeHandler;

    @Value("${cdc.mysql.host:localhost}")
    private String mysqlHost;

    @Value("${cdc.mysql.port:3306}")
    private int mysqlPort;

    @Value("${cdc.mysql.user:commerce}")
    private String mysqlUser;

    @Value("${cdc.mysql.password:commerce_pass}")
    private String mysqlPassword;

    @Value("${cdc.mysql.database:order_db}")
    private String mysqlDatabase;

    private DebeziumEngine<RecordChangeEvent<SourceRecord>> engine;
    private ExecutorService executor;

    @PostConstruct
    public synchronized void start() {
        if (engine != null) {
            return;
        }
        Properties props = new Properties();
        props.setProperty("name", "order-db-connector");
        props.setProperty("connector.class", "io.debezium.connector.mysql.MySqlConnector");
        props.setProperty("offset.storage", "org.apache.kafka.connect.storage.FileOffsetBackingStore");
        props.setProperty("offset.storage.file.filename", "/tmp/offsets.dat");
        props.setProperty("offset.flush.interval.ms", "60000");
        props.setProperty("schema.history.internal", "io.debezium.storage.file.history.FileSchemaHistory");
        props.setProperty("schema.history.internal.file.filename", "/tmp/schemahistory.dat");
        props.setProperty("database.hostname", mysqlHost);
        props.setProperty("database.port", String.valueOf(mysqlPort));
        props.setProperty("database.user", mysqlUser);
        props.setProperty("database.password", mysqlPassword);
        props.setProperty("database.server.id", "85744");
        props.setProperty("topic.prefix", "order-db-server");
        props.setProperty("database.include.list", mysqlDatabase);
        props.setProperty("table.include.list", mysqlDatabase + ".orders");
        props.setProperty("snapshot.mode", "schema_only");
        props.setProperty("tombstones.on.delete", "false");
        props.setProperty("decimal.handling.mode", "string");
        props.setProperty("time.precision.mode", "connect");
        props.setProperty("key.converter", "org.apache.kafka.connect.json.JsonConverter");
        props.setProperty("key.converter.schemas.enable", "false");
        props.setProperty("value.converter", "org.apache.kafka.connect.json.JsonConverter");
        props.setProperty("value.converter.schemas.enable", "false");

        engine = buildEngine(props);
        executor = Executors.newSingleThreadExecutor();
        executor.execute(engine);
        log.info("Debezium engine started for database {}:{}/{}", mysqlHost, mysqlPort, mysqlDatabase);
    }

    DebeziumEngine<RecordChangeEvent<SourceRecord>> buildEngine(Properties props) {
        return DebeziumEngine.create(ChangeEventFormat.of(Connect.class))
                .using(props)
                .notifying(recordChangeEvent -> {
                    log.debug("Debezium event received: {}", recordChangeEvent.record().topic());
                    orderChangeHandler.handle(recordChangeEvent.record());
                })
                .using((success, message, error) -> {
                    if (!success) {
                        log.error("Debezium engine completed with error: {}", message, error);
                    } else {
                        log.info("Debezium engine completed successfully: {}", message);
                    }
                })
                .build();
    }

    @PreDestroy
    public synchronized void stop() {
        if (engine == null) {
            return;
        }
        try {
            engine.close();
        } catch (IOException e) {
            log.warn("Error closing Debezium engine", e);
        } finally {
            executor.shutdownNow();
            engine = null;
            executor = null;
        }
    }
}
