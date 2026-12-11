# Commerce Engine 完整改造计划

> **计划依据**：[`远程代码深度差异分析报告_2026-12-11.md`](./远程代码深度差异分析报告_2026-12-11.md)（v2.1 经事实核查修正版）  
> **核心定位**：从"骨架已存在"升级到"生产级可靠性"  
> **总工期**：18 周（约 4.5 个月）  
> **设计哲学**：渐进式改造、Feature Toggle 保护、向后兼容、先骨架后血肉

---

## 一、总览

### 1.1 改造目标

将本地平台从"可编译的骨架"升级为具备以下能力的生产级运行时聚合平台：

1. **四大运行时完整运行**：commerce-runtime、payment-runtime、integration-runtime、management-runtime
2. **消息基础设施生产级可靠**：Inbox 原子消费（SHA-256 指纹 + 行锁 + 版本追踪）、Outbox 可靠发布（MANDATORY 事务 + 租约竞争）
3. **多租户身份验证与数据所有权**：JWT 身份验证（CUSTOMER/GUEST/SERVICE）+ 数据所有权操作封装
4. **DevSecOps 工程门禁**：Trivy 依赖扫描、gitleaks 秘钥扫描、harness 自测试
5. **可观测性前端化**：admin-console 可观测性中心（对账看板、链路追踪、混沌演练）

### 1.2 Wave 划分与依赖关系

```
Wave 1 (4w) ──> Wave 2 (3w) ──> Wave 3 (3w) ──> Wave 4 (4w) ──> Wave 5 (2w) ──> Wave 6 (2w)
运行时骨架      消息基础设施      身份与所有权      业务架构填充      工具链/可观测性    测试矩阵
     │               │               │               │
     └───────────────┴───────────────┴───────────────┘
              所有 Wave 依赖 Wave 1 的运行时骨架
```

| Wave | 主题 | 工期 | 优先级 | 关键产出 |
|------|------|------|-------|---------|
| **W1** | 运行时骨架补全 | 4 周 | **P0** | commerce-runtime 生产级 + payment/integration/management 三大新运行时 |
| **W2** | 消息基础设施升级 | 3 周 | **P0** | InboxProcessor 生产级 + OutboxWriter 成熟化 + OutboxEvent 字段补全 + OutboxLeaseService |
| **W3** | 身份验证与所有权 | 3 周 | **P1** | CommerceIdentityVerifier + CommerceOwnershipOperations + 旁路实体补全 |
| **W4** | 运行时内部业务架构 | 4 周 | **P1** | acceptance/projection/oms/ownership 五大业务包落地 |
| **W5** | 工程工具链与可观测性 | 2 周 | **P2** | Trivy/gitleaks 扫描 + admin-console av/ 补全（9 个组件） |
| **W6** | 测试矩阵与质量门禁 | 2 周 | **P2** | Inbox/Outbox 原子性测试 + Role 守卫测试 + E2E 测试矩阵 |

### 1.3 核心设计原则

1. **Feature Toggle 保护**：所有新组件通过 `@ConditionalOnProperty` 开关控制，默认关闭，验证通过后开启
2. **向后兼容**：数据库迁移使用 `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`，不破坏现有数据
3. **先编译后运行**：每个 Wave 内的任务按"编译通过 → 单元测试通过 → 集成测试通过"顺序推进
4. **运行时隔离**：四大运行时之间不共享业务 Bean，只共享 platform 层基础设施

---

## 二、Wave 1：运行时骨架补全（4 周）

### 2.1 核心问题

本地 `commerce-runtime` 是一个**空壳**——能编译、能启动、不能干活：
- ❌ 无 `@EntityScan` → JPA 实体无法发现
- ❌ 无 `@EnableJpaRepositories` → Repository 无法注入
- ❌ 无 `@EnableJpaAuditing` → 审计字段失效
- ❌ 无 profile 守卫 → 无法区分 API/Worker 角色
- ❌ 无 Flyway 集成 → `ce-application` 迁移不执行
- ❌ 无 RabbitAdmin 拓扑初始化 → RabbitMQ 声明缺失
- ❌ 无自动配置排除 → MongoDB/Redis/Elasticsearch 冗余启动

### 2.2 W1.1：补全 commerce-runtime（Week 1-2）

**修改文件**：`apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/CommerceRuntimeApplication.java`

```java
package com.deepcommerce.apps.commerce;

import com.deepcommerce.common.persistence.config.CommonPersistenceAutoConfiguration;
import com.deepcommerce.common.persistence.flyway.ApplicationMigrationComposer;
import com.deepcommerce.common.web.config.CommonWebAutoConfiguration;
import com.deepcommerce.platform.config.CommonEventAutoConfiguration;
import com.deepcommerce.platform.messaging.config.RabbitDlxTopology;
import com.deepcommerce.platform.messaging.config.RetryDlxTopology;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.sql.init.dependency.DatabaseInitializationDependencyConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

@SpringBootApplication(
    exclude = {FlywayAutoConfiguration.class, CommonPersistenceAutoConfiguration.class,
               CommonEventAutoConfiguration.class, CommonWebAutoConfiguration.class},
    excludeName = {
        "org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration",
        "org.springframework.boot.autoconfigure.mongo.MongoReactiveAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.mongo.MongoReactiveRepositoriesAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchRestClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.elasticsearch.ElasticsearchClientAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchDataAutoConfiguration",
        "org.springframework.boot.autoconfigure.data.elasticsearch.ElasticsearchRepositoriesAutoConfiguration"
    })
@EntityScan(basePackages = {
    "com.deepcommerce.apps.commerce.ownership",
    "com.deepcommerce.address.domain.entity",
    "com.deepcommerce.campaign.domain.entity",
    "com.deepcommerce.cart.domain.entity",
    "com.deepcommerce.catalog.domain.entity",
    "com.deepcommerce.customer.domain.entity",
    "com.deepcommerce.detection.domain.entity",
    "com.deepcommerce.inventory.domain.entity",
    "com.deepcommerce.order.domain.entity",
    "com.deepcommerce.store.domain.entity",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaRepositories(basePackages = {
    "com.deepcommerce.address.domain.repository",
    "com.deepcommerce.campaign.domain.repository",
    "com.deepcommerce.cart.domain.repository",
    "com.deepcommerce.catalog.domain.repository",
    "com.deepcommerce.customer.domain.repository",
    "com.deepcommerce.detection.domain.repository",
    "com.deepcommerce.inventory.domain.repository",
    "com.deepcommerce.order.domain.repository",
    "com.deepcommerce.store.domain.repository",
    "com.deepcommerce.platform.consumer",
    "com.deepcommerce.platform.dlq",
    "com.deepcommerce.platform.idempotency",
    "com.deepcommerce.platform.outbox"
})
@EnableJpaAuditing
@Import({DatabaseInitializationDependencyConfigurer.class, RabbitDlxTopology.class, RetryDlxTopology.class,
        com.deepcommerce.platform.config.RabbitEventConfig.class})
public class CommerceRuntimeApplication {
    private static final String CONFIG_NAME = "commerce-runtime";
    private static final String LABEL = "Commerce runtime";
    private static final String API_PROFILE = "commerce-api";
    private static final String WORKER_PROFILE = "commerce-worker";

    public static void main(String[] args) {
        var application = application();
        application.setKeepAlive(true);
        application.run(args);
    }

    static SpringApplication application() {
        var application = new SpringApplication(CommerceRuntimeApplication.class);
        application.setDefaultProperties(Map.of("spring.config.name", CONFIG_NAME));
        return application;
    }

    @Bean
    static BeanFactoryPostProcessor guardCommerceRuntimeSettings(Environment environment) {
        return factory -> {
            var activeProfiles = List.of(environment.getActiveProfiles());
            boolean api = activeProfiles.contains(API_PROFILE);
            boolean worker = activeProfiles.contains(WORKER_PROFILE);
            if (api == worker) {
                throw new IllegalStateException(LABEL + " requires exactly one role: " + API_PROFILE + " or " + WORKER_PROFILE);
            }
            String expectedWebAppType = api ? "servlet" : "none";
            String actual = environment.getProperty("spring.main.web-application-type");
            if (!expectedWebAppType.equals(actual)) {
                throw new IllegalStateException(LABEL + " profile " + (api ? API_PROFILE : WORKER_PROFILE)
                        + " requires spring.main.web-application-type=" + expectedWebAppType);
            }
        };
    }

    @Bean
    FlywayMigrationInitializer commerceMigration(DataSource dataSource) {
        var migration = new ApplicationMigrationComposer().prepare("commerce", dataSource);
        return new FlywayMigrationInitializer(migration);
    }

    @Bean(initMethod = "initialize")
    RabbitAdmin commerceTopology(ConnectionFactory connectionFactory) {
        var admin = new RabbitAdmin(connectionFactory);
        admin.setAutoStartup(false);
        admin.setIgnoreDeclarationExceptions(false);
        return admin;
    }
}
```

**测试增强**：

```java
// CommerceRuntimeStartupTest.java —— 拆分为 API + Worker 两个测试类
@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-api")
class CommerceRuntimeApiStartupTest {
    @Test
    void contextLoads() { }
}

@SpringBootTest(classes = CommerceRuntimeApplication.class)
@ActiveProfiles("commerce-worker")
class CommerceRuntimeWorkerStartupTest {
    @Test
    void contextLoads() { }
}
```

**新增测试**：`CommerceRuntimeRoleTest.java`

```java
class CommerceRuntimeRoleTest {
    @Test
    void refusesMissingAndConflictingRolesBeforeConnecting() {
        assertRejected("requires exactly one role", "--CE_COMMERCE_ROLE=");
        assertRejected("requires exactly one role", "--CE_COMMERCE_ROLE=commerce-api,commerce-worker");
    }

    @Test
    void refusesWebTypeOverridesBeforeConnecting() {
        assertRejected("requires spring.main.web-application-type=none",
                "--CE_COMMERCE_ROLE=commerce-worker", "--spring.main.web-application-type=servlet");
    }

    private void assertRejected(String message, String... roleSettings) {
        var args = Stream.concat(Stream.of("--server.port=0",
                        "--spring.datasource.url=jdbc:mysql://127.0.0.1:1/no_database"), Arrays.stream(roleSettings))
                .toArray(String[]::new);
        assertThatThrownBy(() -> {
            try (var ignored = CommerceRuntimeApplication.application().run(args)) {
                throw new AssertionError("Invalid Commerce role settings must prevent startup");
            }
        }).hasStackTraceContaining("Commerce runtime " + message);
    }
}
```

**W1.1 验收标准**：
- [ ] `./mvnw clean compile -pl apps/commerce-runtime -am` 编译通过
- [ ] `./mvnw test -pl apps/commerce-runtime` 通过（含 API + Worker + Role 守卫测试）
- [ ] `CommerceRuntimeApplication` 包含 `@EntityScan` + `@EnableJpaRepositories` + `@EnableJpaAuditing`
- [ ] `ApplicationMigrationComposer.prepare("commerce", dataSource)` 在启动时被调用
- [ ] `RabbitAdmin` Bean 在启动时声明拓扑

### 2.3 W1.2：创建 payment-runtime（Week 3）

**新建文件**：`apps/payment-runtime/pom.xml`

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project ...>
    <parent>
        <groupId>com.deepcommerce</groupId>
        <artifactId>commerce-engine-parent</artifactId>
        <version>0.1.0-SNAPSHOT</version>
    </parent>
    <artifactId>payment-runtime</artifactId>
    <dependencies>
        <!-- Platform -->
        <dependency><groupId>com.deepcommerce</groupId><artifactId>common-core</artifactId></dependency>
        <dependency><groupId>com.deepcommerce</groupId><artifactId>common-web</artifactId></dependency>
        <dependency><groupId>com.deepcommerce</groupId><artifactId>common-event</artifactId></dependency>
        <dependency><groupId>com.deepcommerce</groupId><artifactId>common-persistence</artifactId></dependency>
        <dependency><groupId>com.deepcommerce</groupId><artifactId>common-security</artifactId></dependency>
        <dependency><groupId>com.deepcommerce</groupId><artifactId>contracts-java</artifactId></dependency>
        <!-- Phase 1: payment domain -->
        <dependency><groupId>com.deepcommerce</groupId><artifactId>payment-service</artifactId></dependency>
        <!-- Test -->
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
        <dependency><groupId>com.h2database</groupId><artifactId>h2</artifactId><scope>test</scope></dependency>
    </dependencies>
    <build>
        <plugins><plugin><groupId>org.springframework.boot</groupId><artifactId>spring-boot-maven-plugin</artifactId></plugin></plugins>
    </build>
</project>
```

**新建文件**：`apps/payment-runtime/src/main/java/com/deepcommerce/apps/payment/PaymentRuntimeApplication.java`

参照远程代码结构，包含：
- `@EntityScan(basePackageClasses = {Payment.class, PaymentOwnership.class, ...})`
- `@EnableJpaRepositories(basePackageClasses = {PaymentRepository.class, ...})`
- `@EnableJpaAuditing`
- `guardPaymentRuntimeSettings` BeanFactoryPostProcessor
- `paymentMigration` FlywayMigrationInitializer
- `paymentTopology` RabbitAdmin

**W1.2 验收标准**：
- [ ] `apps/payment-runtime/pom.xml` 存在且编译通过
- [ ] `./mvnw test -pl apps/payment-runtime` 通过（contextLoads）

### 2.4 W1.3：创建 integration-runtime（Week 3）

**新建文件**：`apps/integration-runtime/pom.xml` + `IntegrationRuntimeApplication.java`

- 依赖：`oms-baison-adapter`、`oms-baozun-adapter`、`oms-sap-adapter` 等适配器模块
- 包含 `IntegrationOmsEndpoint`、`OmsRoutingConfiguration`

**W1.3 验收标准**：
- [ ] `apps/integration-runtime/pom.xml` 存在且编译通过
- [ ] `./mvnw test -pl apps/integration-runtime` 通过

### 2.5 W1.4：创建 management-runtime（Week 4）

**新建文件**：`apps/management-runtime/pom.xml` + `ManagementRuntimeApplication.java`

- 依赖：`configuration-service`、`admin-bff-service`
- 包含 `ManagementConfigurationDraftEndpoint`、`ManagementAdminOrderEndpoint`、`ManagementOrderExportTasksEndpoint`

**W1.4 验收标准**：
- [ ] `apps/management-runtime/pom.xml` 存在且编译通过
- [ ] `./mvnw test -pl apps/management-runtime` 通过

### 2.6 W1 风险与回滚

| 风险 | 缓解措施 |
|------|---------|
| EntityScan 包名遗漏导致启动失败 | 分阶段验证：先核心域（order/cart/catalog），再扩展；启动失败时根据异常精确补包 |
| 新增运行时与现有服务 Bean 冲突 | `RuntimeBeanConflictDetector` 已存在，启动时自动检测 |
| Flyway 与现有迁移冲突 | `ApplicationMigrationComposer` 只管理 `ce-application` 目录，不影响各服务独立迁移 |

---

## 三、Wave 2：消息基础设施升级（3 周）

### 3.1 核心问题

1. **OutboxEvent 字段严重不足**：本地 11 字段 vs 远程 21 字段，缺 event_id/tenant_id/source_service/release_id/correlation_id/channel/store_code/biz_key/lease_token/lease_until
2. **ConsumedEvent 约束设计缺陷**：本地 `event_id` 单列唯一，远程 `(tenant_id, handler_name, event_id)` 复合唯一
3. **InboxProcessor 不是生产级**：弱 hashCode 指纹、无 FOR UPDATE 行锁、无 inbox_aggregate_versions 表
4. **OutboxWriter 事务边界不明确**：缺 MANDATORY、缺 CreationFactsProvider
5. **OutboxLeaseService 缺失**：多实例部署时无法避免重复发布

### 3.2 W2.1：数据库迁移——OutboxEvent 扩展 + inbox_aggregate_versions 新建（Week 1）

**新建文件**：`platform/common-persistence/src/main/resources/db/ce-application/commerce/V28__outbox_enhancements.sql`

```sql
-- OutboxEvent 扩展字段
ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS event_id VARCHAR(64) AFTER id,
    ADD COLUMN IF NOT EXISTS tenant_id VARCHAR(64) AFTER event_id,
    ADD COLUMN IF NOT EXISTS source_service VARCHAR(128) AFTER tenant_id,
    ADD COLUMN IF NOT EXISTS release_id VARCHAR(128) AFTER trace_id,
    ADD COLUMN IF NOT EXISTS correlation_id VARCHAR(128) AFTER release_id,
    ADD COLUMN IF NOT EXISTS channel VARCHAR(64) AFTER correlation_id,
    ADD COLUMN IF NOT EXISTS store_code VARCHAR(64) AFTER channel,
    ADD COLUMN IF NOT EXISTS biz_key VARCHAR(256) AFTER store_code,
    ADD COLUMN IF NOT EXISTS lease_token VARCHAR(64) AFTER processed_at,
    ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP AFTER lease_token;

CREATE INDEX IF NOT EXISTS idx_outbox_event_id ON outbox_events(event_id);
CREATE INDEX IF NOT EXISTS idx_outbox_tenant ON outbox_events(tenant_id, source_service);
CREATE INDEX IF NOT EXISTS idx_outbox_lease ON outbox_events(lease_token, lease_until);

-- inbox_aggregate_versions 表（InboxProcessor 版本追踪）
CREATE TABLE IF NOT EXISTS inbox_aggregate_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tenant_id VARCHAR(64) NOT NULL,
    consumer_name VARCHAR(128) NOT NULL,
    aggregate_source VARCHAR(128) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    last_version BIGINT NOT NULL DEFAULT 0,
    last_event_id VARCHAR(64),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE KEY uq_inbox_aggregate_version (tenant_id, consumer_name, aggregate_source, aggregate_id),
    KEY idx_inbox_aggregate_consumer (tenant_id, consumer_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**修改文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/outbox/OutboxEvent.java`

按远程代码结构扩展字段（`eventId`、`tenantId`、`sourceService`、`releaseId`、`correlationId`、`channel`、`storeCode`、`bizKey`、`leaseToken`、`leaseUntil`），添加 `@Column(updatable = false)` 到不可变字段，添加 `create()` 工厂方法和 `@PrePersist` 验证。

**W2.1 验收标准**：
- [ ] `V28__outbox_enhancements.sql` 在 H2 和 MySQL 上都能执行
- [ ] `OutboxEvent` 实体编译通过，新增 10 个字段

### 3.3 W2.2：ConsumedEvent 约束修正（Week 1）

**修改文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/consumer/ConsumedEvent.java`

```java
@Table(name = "consumed_events", 
    uniqueConstraints = @UniqueConstraint(
        name = "uq_inbox_tenant_consumer_event", 
        columnNames = {"tenant_id", "handler_name", "event_id"}
    ),
    indexes = {
        @Index(name = "idx_consumed_event_id", columnList = "eventId"),
        @Index(name = "idx_inbox_tenant_handler", columnList = "tenantId,handlerName"),
        @Index(name = "idx_inbox_aggregate", columnList = "aggregateSource,aggregateId"),
        @Index(name = "idx_inbox_outcome", columnList = "outcome,createdAt")
    }
)
```

**注意**：将原有 `event_id` 上的 `@Column(unique = true)` 移除，改为表级复合唯一约束。

**W2.2 验收标准**：
- [ ] `ConsumedEvent` 编译通过
- [ ] `./mvnw test -pl platform/common-event` 通过

### 3.4 W2.3：InboxProcessor 升级（Week 2）

**修改文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/consumer/InboxProcessor.java`

从 JPA/Repository 模式升级为 JdbcTemplate/TransactionTemplate 模式：

```java
@Component
public class InboxProcessor {
    public enum Outcome { APPLIED, DUPLICATE, STALE }
    @FunctionalInterface
    public interface Handler { void handle(CloudEvent event) throws Exception; }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public InboxProcessor(DataSource dataSource, PlatformTransactionManager manager) {
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(manager);
    }

    public Outcome consume(String consumer, String expectedEventType, CloudEvent event, Handler handler) {
        var facts = validate(consumer, expectedEventType, event);
        return transaction.execute(status -> apply(facts, event, handler));
    }

    private Outcome apply(Facts facts, CloudEvent event, Handler handler) {
        // 1. 历史兼容检查
        // 2. 幂等插入 ON DUPLICATE KEY UPDATE id=id
        // 3. 指纹比对
        // 4. 令牌竞争
        // 5. 聚合版本检查（inbox_aggregate_versions FOR UPDATE）
        // 6. 业务处理
        // 7. 版本更新 + 状态完成
    }
    // ... validate()、fingerprint()、complete() 等方法
}
```

**关键变更点**：
1. 构造函数改为 `(DataSource, PlatformTransactionManager)`
2. `consume()` 方法签名改为 `Handler` 接口（非 `Consumer<CloudEvent>`）
3. 添加 `validate()` 严格校验方法
4. 指纹算法改为 SHA-256
5. 使用 `inbox_aggregate_versions` 表替代 `MAX(aggregate_version)` 查询

**W2.3 验收标准**：
- [ ] `InboxProcessor` 编译通过
- [ ] `./mvnw test -pl platform/common-event` 通过
- [ ] 单元测试覆盖：APPLIED（正常消费）、DUPLICATE（重复消费）、STALE（旧版本）

### 3.5 W2.4：OutboxWriter 升级 + OutboxCreationFactsProvider（Week 2-3）

**新建文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/outbox/OutboxCreationFacts.java`

```java
public record OutboxCreationFacts(
    String tenantId, String sourceService, Long aggregateVersion,
    String traceId, String releaseId, String correlationId,
    String channel, String storeCode, String bizKey) {
    // 校验逻辑
}
```

**新建文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/outbox/OutboxCreationFactsProvider.java`

```java
public interface OutboxCreationFactsProvider {
    OutboxCreationFacts forAggregate(String aggregateType, String aggregateId);
}
```

**修改文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/outbox/OutboxWriter.java`

```java
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OutboxWriter {
    private final OutboxEventRepository repository;
    private final ObjectProvider<OutboxCreationFactsProvider> providers;

    public OutboxWriter(OutboxEventRepository repository, ObjectProvider<OutboxCreationFactsProvider> providers) {
        this.repository = repository;
        this.providers = providers;
    }

    public OutboxEvent enqueue(String aggregateType, String aggregateId, String eventType,
                               String payload, String destination) {
        var provider = providers.getIfUnique();
        if (provider == null) throw new IllegalStateException("Trusted Outbox creation facts provider is unavailable");
        return append(provider.forAggregate(aggregateType, aggregateId), aggregateType, aggregateId,
                eventType, payload, destination);
    }

    public OutboxEvent append(OutboxCreationFacts facts, String aggregateType, String aggregateId,
                              String eventType, String payload, String destination) {
        return repository.save(OutboxEvent.create(facts, aggregateType, aggregateId, eventType, payload, destination));
    }
}
```

**W2.4 验收标准**：
- [ ] `OutboxWriter` 编译通过
- [ ] `@Transactional(MANDATORY)` 生效（无事务时抛异常）
- [ ] `OutboxCreationFactsProvider` 接口可被具体实现扩展

### 3.6 W2.5：OutboxLeaseService 构建（Week 3）

**新建文件**：`platform/common-event/src/main/java/com/deepcommerce/platform/outbox/OutboxLeaseService.java`

参照远程代码实现（40 行），包含：
- `Claim` record（event + token）
- `claim(Duration lease)`：REQUIRES_NEW 事务，lockNextClaimable + claim
- `complete(Claim claim)`：释放租约

**Repository 扩展**：在 `OutboxEventRepository` 中添加：
- `List<OutboxEvent> lockNextClaimable()`（`SELECT ... FOR UPDATE SKIP LOCKED`）
- `int claim(Long id, String token, long leaseUntilMicros)`
- `int completeClaim(Long id, String token)`

**W2.5 验收标准**：
- [ ] `OutboxLeaseService` 编译通过
- [ ] 多实例并发测试通过（仅一个实例能 claim 到同一条记录）

### 3.7 W2 风险与回滚

| 风险 | 缓解措施 |
|------|---------|
| OutboxEvent 新增字段导致现有数据不兼容 | `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`，旧数据 nullable |
| InboxProcessor 升级导致消费逻辑变化 | Feature Toggle `ce.inbox.enabled=false` 时走旧逻辑 |
| inbox_aggregate_versions 表缺失导致启动失败 | 迁移脚本放在 `ce-application/commerce/V28`，启动前自动执行 |

---

## 四、Wave 3：身份验证与所有权（3 周）

### 4.1 核心问题

1. **CommerceIdentityVerifier 完全缺失**：无 JWT 多租户验证、无 CUSTOMER/GUEST/SERVICE 身份类型
2. **CommerceOwnershipOperations 完全缺失**：无数据所有权操作封装、无 Guest 订单支持
3. **OrderOwnership / CartOwnership 旁路实体可能不完整**：需确认本地是否有完整的所有权 Repository

### 4.2 W3.1：CommerceIdentityVerifier（Week 1）

**新建文件**：`apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/identity/CommerceIdentityVerifier.java`

参照远程代码（138 行），包含：
- `Kind` 枚举：CUSTOMER、GUEST、SERVICE
- `Caller` record：tenant、kind、issuer、audience、subject、exportOperator
- `authenticate()`、`authenticateService()`、`authenticateExportSubmit()`
- JWT 签名验证（通过 `JwtUtils.verify`）
- Token 状态检查（ACTIVE/REVOKED）

**依赖确认**：需要 `IdentityEndpoint.requireTrustedUri()` 和 `JwtUtils.verify()` 本地已存在。

**W3.1 验收标准**：
- [ ] `CommerceIdentityVerifier` 编译通过
- [ ] 单元测试覆盖：合法 Bearer Token、非法 Token、过期 Token、多租户不匹配

### 4.3 W3.2：CommerceIdentitySource（Week 1）

**新建文件**：
- `CommerceIdentitySource.java`（接口）
- `ConfiguredCommerceIdentitySource.java`（配置源实现）
- `ServiceScopeGrants.java`（服务范围授权）

**W3.2 验收标准**：
- [ ] 接口 + 实现编译通过
- [ ] `CommerceIdentityVerifier` 能正确注入 `CommerceIdentitySource`

### 4.4 W3.3：CommerceOwnershipOperations（Week 2-3）

**新建文件**：`apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/ownership/CommerceOwnershipOperations.java`

参照远程代码（225 行），包含：
- `saveNewOrder` / `saveNewOrderForService` / `saveNewGuestOrder`
- `saveNewCart` / `saveNewCartForService` / `saveNewGuestCart`
- `findGuestCart` / `findGuestOrder` / `findOrderByNumber` / `findCartByNumber`
- `pageOrders` / `pageCarts`
- `pinOrderLineStock`
- `guestKey()`：SHA-256 派生（issuer + subject）
- `requireAssignment()` / `requireTenant()`

**依赖确认**：需要本地存在：
- `OrderOwnershipRepository`、`CartOwnershipRepository`
- `OrderLineStockSnapshotRepository`
- `SellingScopeAssignments`

**W3.3 验收标准**：
- [ ] `CommerceOwnershipOperations` 编译通过
- [ ] 单元测试覆盖：正常保存、Guest 订单保存、越权访问拒绝

### 4.5 W3 风险与回滚

| 风险 | 缓解措施 |
|------|---------|
| OrderOwnership/CartOwnership 实体/Repository 本地缺失 | 先检查本地是否存在，如不存在则先创建旁路实体 |
| JWT 验证依赖缺失 | `JwtUtils` 和 `IdentityEndpoint` 本地已存在，直接复用 |

---

## 五、Wave 4：运行时内部业务架构（4 周）

### 5.1 核心问题

本地 commerce-runtime 没有任何业务包，远程已构建 acceptance/projection/identity/oms/ownership 五大包。

### 5.2 W4.1：acceptance 包——接单模式（Week 1）

**新建文件**（8 个）：

```
apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/acceptance/
  CheckoutOrderEndpoint.java          —— REST 端点，@Profile("commerce-api")
  CheckoutAdmissionAuthority.java     —— 准入授权接口
  CheckoutOrderInput.java             —— 输入模型
  CheckoutOrderInputBinding.java      —— 输入绑定（ObjectMapper）
  CheckoutQuoteStore.java             —— 报价存储
  OrderAcceptanceCommand.java         —— 接单命令
  QuoteSnapshot.java                  —— 报价快照
  QuotedOrderWrites.java              —— 写入操作
```

**核心逻辑**：`CheckoutOrderEndpoint.create()` 处理 `POST /api/v1/orders`，流程：
1. `identities.authenticateService(authorization)` → 验证调用方
2. `authorities.getIfUnique()` → 获取准入授权
3. `inputs.bind(channel, request.getInputStream())` → 绑定输入
4. `authority.authorize(caller, input)` → 授权校验
5. `acceptance.acceptCheckout(...)` → 执行接单

**W4.1 验收标准**：
- [ ] `CheckoutOrderEndpoint` 编译通过
- [ ] `POST /api/v1/orders` 端点可访问（返回 201 CREATED 或对应错误码）

### 5.3 W4.2：projection 包——搜索投影模式（Week 2）

**新建文件**（8 个）：

```
apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/projection/
  OrderSearchProjection.java          —— 投影 record（含 TransactionScope 四元组）
  OrderSearchProjectionReader.java    —— 读取端
  ElasticsearchOrderProjection.java   —— ES 投影写入
  OrderSearchProjectionOrigin.java    —— 投影来源
  OrderSearchReplayAuthority.java     —— 重放授权
  OrderSearchReplayCommand.java       —— 重放命令
  OrderSearchWorkerConfiguration.java —— Worker 配置
```

**核心数据**：`OrderSearchProjection` record 包含：
- `orderId`、`version`
- `tenantId`、`maisonId`、`marketId`、`sellingLegalEntityId`（TransactionScope 四元组）
- `orderNo`、`externalOrderNumber`、`channel`、`status`
- `customerId`、`customerExternalId`、`totalAmount`、`currency`
- `riskDecision`、`ecomManagerDecision`、`createdAt`

**W4.2 验收标准**：
- [ ] `OrderSearchProjection` 编译通过
- [ ] `OrderSearchProjection.capture(Order, TransactionScope)` 能正确提取投影数据

### 5.4 W4.3：oms 包——OMS 网关模式（Week 3）

**新建文件**（4 个）：

```
apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/oms/
  CommerceOmsGateway.java     —— OMS 网关
  CommerceOmsTransport.java   —— 传输层
  CommerceOmsCredentials.java —— 凭证管理
```

**W4.3 验收标准**：
- [ ] `CommerceOmsGateway` 编译通过

### 5.5 W4.4：ownership 包——数据所有权操作扩展（Week 3-4）

**新建文件**（14 个中的核心 8 个）：

```
apps/commerce-runtime/src/main/java/com/deepcommerce/apps/commerce/ownership/
  CommerceOrderLogistics.java           —— 订单物流查询
  CommerceOrderReporting.java           —— 订单报表
  CommerceOrderExportJobs.java          —— 导出任务管理
  CommerceOrderExportWorker.java        —— 导出 Worker（@Profile("commerce-worker")）
  OrderCsvRenderer.java                 —— CSV 渲染
  OrderExportArtifacts.java             —— 导出产物管理
  SagaInstanceOwnership.java            —— Saga 实例所有权
  ScopedCommandReceipts.java            —— 命令收据
```

**W4.4 验收标准**：
- [ ] 所有 ownership 类编译通过
- [ ] `CommerceOrderExportWorker` 在 `commerce-worker` profile 下正确注册

### 5.6 W4 风险与回滚

| 风险 | 缓解措施 |
|------|---------|
| acceptance 包依赖 Wave 3 的 IdentityVerifier | Wave 4 必须在 Wave 3 完成后启动 |
| projection 包依赖 Elasticsearch | 先实现内存版投影，ES 集成延后 |
| ownership 包依赖 Wave 3 的 OwnershipOperations | Wave 4 与 Wave 3 有 1 周重叠缓冲 |

---

## 六、Wave 5：工程工具链与可观测性（2 周）

### 6.1 W5.1：DevSecOps 工具链（Week 1）

**新建文件**：`scripts/scan_dependencies.py`

- Trivy 二进制自动下载（macOS ARM64 / Linux x64）
- SHA-256 校验
- Maven 依赖树解析
- 漏洞扫描报告生成

**新建文件**：`scripts/scan_dast.py`

- 动态应用安全扫描

**新建文件**：`scripts/gitleaks_tool.py`

- gitleaks 秘钥泄漏扫描

**Makefile 更新**：

```makefile
harness-check:
	python3 scripts/ce_harness.py validate
	python3 scripts/ce_harness.py migrations
	python3 scripts/ce_harness.py doctor
	python3 scripts/scan_secrets.py
	python3 scripts/scan_dependencies.py || true
	python3 scripts/gitleaks_tool.py || true
```

**W5.1 验收标准**：
- [ ] `make harness-check` 通过（安全扫描失败不阻断，输出报告）

### 6.2 W5.2：admin-console 可观测性中心补全（Week 2）

本地已有 `pages/av/` 基础框架（Trace/Waterfall/Replay），需补充远程额外拥有的 9 个组件：

**新建文件**：
```
admin-console/src/pages/av/components/
  ReconciliationDashboard.tsx   —— 对账看板
  GraphView.tsx                 —— 依赖拓扑图
  MttrReportView.tsx            —— 平均恢复时间报表
  DegradationMatrixView.tsx     —— 降级策略矩阵
  ChaosDrillView.tsx            —— 混沌演练面板
  SagaCompensationView.tsx      —— Saga 补偿视图
  AdapterGalleryView.tsx        —— 适配器画廊
  ScriptLibraryView.tsx         —— 脚本库
  TheaterView.tsx               —— 演示剧场
```

**更新**：`admin-console/src/pages/av/index.tsx` 增加新标签页路由。

**W5.2 验收标准**：
- [ ] admin-console 编译通过（`npm run build`）
- [ ] `/av` 路由可访问，所有标签页正常切换

---

## 七、Wave 6：测试矩阵与质量门禁（2 周）

### 7.1 W6.1：平台层生产级测试（Week 1）

**新建文件**：`platform/common-event/src/test/java/com/deepcommerce/platform/consumer/InboxAtomicityMySqlTest.java`

- 使用 Testcontainers + MySQL 验证 Inbox 原子消费
- 覆盖：并发重复消费、乱序事件拒绝、指纹不匹配拒绝

**新建文件**：`platform/common-event/src/test/java/com/deepcommerce/platform/outbox/OutboxReliabilityTest.java`

- 验证 Outbox 可靠发布
- 覆盖：事务回滚时 Outbox 不写入、发布成功后标记 processed

**新建文件**：`platform/common-persistence/src/test/java/com/deepcommerce/common/persistence/flyway/AtomicInboxMigrationTest.java`

- 验证 `V28__outbox_enhancements.sql` 迁移正确性

### 7.2 W6.2：运行时层测试 + E2E（Week 2）

**新建文件**：`apps/commerce-runtime/src/test/java/com/deepcommerce/apps/commerce/CommerceRuntimeRoleTest.java`

- 验证缺失角色、冲突角色、web-type 覆盖均拒绝启动

**新建文件**：`e2e-tests/src/test/java/com/deepcommerce/e2e/E2EOrderPlacementTest.java`

- 端到端下单流程：创建订单 → 支付 → 库存扣减 → 订单确认

**新建文件**：`e2e-tests/src/test/java/com/deepcommerce/e2e/E2EPaymentFlowTest.java`

- 端到端支付流程

**W6.2 验收标准**：
- [ ] `./mvnw test -pl e2e-tests` 通过（或至少核心场景通过）

---

## 八、完整执行时间线

```
Month 1:
  Week 1-2  ──> W1.1 commerce-runtime 补全
  Week 3    ──> W1.2 payment-runtime + W1.3 integration-runtime
  Week 4    ──> W1.4 management-runtime

Month 2:
  Week 5    ──> W2.1 数据库迁移 + W2.2 ConsumedEvent 约束修正
  Week 6    ──> W2.3 InboxProcessor 升级 + W2.4 OutboxWriter 升级
  Week 7    ──> W2.5 OutboxLeaseService + W3.1 CommerceIdentityVerifier
  Week 8    ──> W3.2 CommerceIdentitySource + W3.3 CommerceOwnershipOperations

Month 3:
  Week 9    ──> W4.1 acceptance 包
  Week 10   ──> W4.2 projection 包
  Week 11   ──> W4.3 oms 包 + W4.4 ownership 包（前半）
  Week 12   ──> W4.4 ownership 包（后半）

Month 4:
  Week 13   ──> W5.1 DevSecOps 工具链
  Week 14   ──> W5.2 admin-console 可观测性中心
  Week 15   ──> W6.1 平台层生产级测试
  Week 16   ──> W6.2 运行时层测试 + E2E
  Week 17-18 ──> 缓冲（Bug 修复、性能调优、文档补全）
```

---

## 九、风险矩阵与回滚策略

| 风险 | 可能性 | 影响 | 缓解措施 | 回滚方案 |
|------|-------|------|---------|---------|
| EntityScan 包名遗漏导致运行时启动失败 | 中 | 高 | 分阶段验证，根据异常精确补包 | 回滚 Application.java 到上一版本 |
| InboxProcessor 升级导致消息消费异常 | 中 | 高 | Feature Toggle `ce.inbox.enabled=false` | 关闭 Toggle，回滚到 JPA 版 |
| OutboxEvent 新增字段导致现有写入失败 | 低 | 高 | `IF NOT EXISTS` + nullable 默认值 | 回滚实体类到旧版本 |
| 新运行时 Bean 冲突 | 中 | 中 | `RuntimeBeanConflictDetector` 检测 | 从 pom.xml 移除冲突模块 |
| CommerceIdentityVerifier JWT 验证失败 | 低 | 高 | 单元测试覆盖所有 Token 类型 | 移除 `@Profile("commerce-api")` 临时禁用 |
| 工期延期 | 中 | 中 | 每 Wave 预留 10% 缓冲时间 | 延后 P2 级别任务（W5/W6） |

---

## 十、验收总清单

### 10.1 Wave 1 完成标准

- [ ] `./mvnw clean compile -pl apps/commerce-runtime -am` 编译通过
- [ ] `./mvnw test -pl apps/commerce-runtime` 通过（含 API + Worker + Role 守卫）
- [ ] `./mvnw clean compile -pl apps/payment-runtime -am` 编译通过
- [ ] `./mvnw clean compile -pl apps/integration-runtime -am` 编译通过
- [ ] `./mvnw clean compile -pl apps/management-runtime -am` 编译通过

### 10.2 Wave 2 完成标准

- [ ] `V28__outbox_enhancements.sql` 在 H2 + MySQL 上执行成功
- [ ] `OutboxEvent` 实体含 21 个字段，编译通过
- [ ] `ConsumedEvent` 使用复合唯一约束 `(tenant_id, handler_name, event_id)`
- [ ] `InboxProcessor` 使用 JdbcTemplate + SHA-256 + inbox_aggregate_versions
- [ ] `OutboxWriter` 使用 `@Transactional(MANDATORY)` + `OutboxCreationFactsProvider`
- [ ] `OutboxLeaseService` 多实例并发测试通过

### 10.3 Wave 3 完成标准

- [ ] `CommerceIdentityVerifier` 编译通过，单元测试覆盖 3 种身份类型
- [ ] `CommerceOwnershipOperations` 编译通过，单元测试覆盖 Guest/Service 场景
- [ ] `guestKey()` SHA-256 派生逻辑验证通过

### 10.4 Wave 4 完成标准

- [ ] `POST /api/v1/orders` 返回 201 CREATED
- [ ] `OrderSearchProjection.capture()` 正确提取 TransactionScope 四元组
- [ ] `CommerceOrderExportWorker` 在 worker profile 下注册

### 10.5 Wave 5 完成标准

- [ ] `make harness-check` 通过（含 Trivy + gitleaks）
- [ ] admin-console `npm run build` 通过
- [ ] `/av` 路由包含 13 个可观测性组件

### 10.6 Wave 6 完成标准

- [ ] `InboxAtomicityMySqlTest` 通过
- [ ] `OutboxReliabilityTest` 通过
- [ ] `CommerceRuntimeRoleTest` 通过
- [ ] `E2EOrderPlacementTest` 核心场景通过

---

*计划版本：v1.0*  
*制定日期：2026-12-11*  
*预计完成日期：2027-04-09（18 周）*  
*依据文档：远程代码深度差异分析报告 v2.1（经事实核查修正）*
