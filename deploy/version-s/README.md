# Version S isolated integration host

Use JDK 17, Docker with Compose v2, MySQL 8, RabbitMQ and Consul on an isolated development network. From the repository root run the full reactor with tests before launching the jars.

```sh
./mvnw -B -ntp clean verify
```

Provision four independent empty MySQL databases and users. Export CE_COMMERCE_DB_URL, CE_COMMERCE_DB_USER and CE_COMMERCE_DB_PASSWORD, repeating with PAYMENT, INTEGRATION and MANAGEMENT instead of COMMERCE. Each URL is a full JDBC URL. Both Commerce processes use the same database. Never point this candidate at a shared or production schema.

Configure SPRING_RABBITMQ_HOST, SPRING_RABBITMQ_PORT, SPRING_RABBITMQ_USERNAME, SPRING_RABBITMQ_PASSWORD and SPRING_RABBITMQ_VIRTUAL_HOST for Commerce. Also set CE_PAYMENT_MQ_HOST, CE_PAYMENT_MQ_PORT, CE_PAYMENT_MQ_USER, CE_PAYMENT_MQ_PASSWORD and CE_PAYMENT_MQ_VHOST and their INTEGRATION and MANAGEMENT equivalents. Set SPRING_CLOUD_CONSUL_HOST and SPRING_CLOUD_CONSUL_PORT. Supply secrets via the process environment. Leave CE_COMMERCE_ROLE unset when passing explicit profiles.

Run each command in a separate terminal. Start Commerce API before its worker and check migration completion. Allow access from the Docker host gateway only. Admin BFF is a separate Governance process on port 8104.

```sh
java -jar apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar --spring.profiles.active=commerce-api --server.port=8110
java -jar apps/commerce-runtime/target/commerce-runtime-0.1.0-SNAPSHOT.jar --spring.profiles.active=commerce-worker
java -jar apps/payment-runtime/target/payment-runtime-0.1.0-SNAPSHOT.jar --spring.profiles.active=payment-api --spring.main.web-application-type=servlet --server.port=8111 --grpc.server.port=-1
java -jar apps/integration-runtime/target/integration-runtime-0.1.0-SNAPSHOT.jar --spring.profiles.active=integration-api --spring.main.web-application-type=servlet --server.port=8112 --grpc.server.port=-1
java -jar apps/management-runtime/target/management-runtime-0.1.0-SNAPSHOT.jar --spring.profiles.active=management-api --spring.main.web-application-type=servlet --server.port=8113 --grpc.server.port=-1
```

## Migration boundary

The current engineering chain follows CanonicalMigrationManifest. Check the successful versioned rows in each flyway_schema_history after startup and again after restart.

| Database | Resource directory | Expected versions |
| --- | --- | --- |
| Commerce | db/ce-mysql/commerce | 1,22,23,27,37,38,39,40,41,42,43 |
| Payment | db/ce-application/payment | 1,4,8 |
| Integration | db/ce-application/integration | 1,2,3,4,5,6 |
| Management | db/ce-application/management | 1,2,3,4,5,6,7 |

Commerce accepts the V39 engineering prefix with matching Flyway checksums. V40 through V43 come from #39 c6699febe055d515e77d215ed27134e9aeba3b39 and cover physical line links, quote snapshots, order bindings and scoped command receipts. The singular scoped_command_receipt stores new command results. The plural scoped_command_receipts retains its existing entity mapping. Do not copy historical keys or fabricate line links.

The #32 f8c859c6715bf06a967bc44c11fac1fdadd742cf application directory uses those same versions for customization, fulfillment, returns and preorder. That history is incompatible. Do not expose that directory to Commerce Flyway. Roll back only with the matching pre-upgrade snapshot and application revision, never by deleting history rows.

Service-local SQL from product branches is outside these chains. Do not combine migration directories or infer tenant ownership. Stop on unknown history, missing ownership or checksum drift. Preserve the database for review. Test upgrades on a snapshot of an approved predecessor only.

## Console

Use an approved production build of Console with real authentication. Set CE_CONSOLE_DIST to its absolute dist directory containing index.html. The gateway serves this directory read-only and does not supply a login or authentication filter.

```sh
docker compose -f deploy/version-s/compose.yaml run --rm console nginx -t
docker compose -f deploy/version-s/compose.yaml up -d
curl -i http://127.0.0.1:8180/api/v1/unknown
```

Open http://127.0.0.1:8180/ (override with CE_CONSOLE_PORT). Expect JSON 404 for the unknown path. Verify GET /admin/api/v1/auth/workspaces and GET /admin/api/v1/auth/validate on Management 8113 with the Governance endpoints installed. The gateway matches these two exact paths regardless of query parameters and forwards the original query and credentials. Check that similarly prefixed paths and all other /admin/api routes still reach Admin BFF 8104. Verify /api/v1/carts, /api/v1/quotes, /api/v1/orders and /api/v1/inventory/reservations on 8110, /api/v1/payment-intents on 8111, /api/v1/inventory on 8112 and /api/v1/workspaces on 8113 against backend logs. Routing alone does not establish endpoint availability. Product controllers, verified identity scope and the corresponding product migrations must be integrated before acceptance. Never replay a checkout with a new key after a lost response.

Stop with `docker compose -f deploy/version-s/compose.yaml down` and terminate the five JVMs. Preserve databases and receipts for investigation.
