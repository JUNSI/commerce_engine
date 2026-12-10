package com.deepcommerce.common.persistence.flyway;

import com.deepcommerce.campaign.domain.entity.Campaign;
import com.deepcommerce.subscription.domain.entity.Subscription;
import com.deepcommerce.fapiao.domain.entity.Fapiao;
import com.deepcommerce.notification.domain.entity.Notification;
import com.deepcommerce.notification.domain.entity.NotificationTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Physical model compatibility only: does not run offers, renewals, invoice issuance or messaging. */
@Testcontainers
class EngagementApplicationSchemaTest {
    @Container static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0").withDatabaseName("commerce_engagement_fixture");
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private ApplicationMigrationComposer composer;

    @BeforeEach void resetAndMigrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(),MYSQL.getUsername(),MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        for (String dependent : List.of("order_checkout_quote", "checkout_quote_snapshot", "checkout_cart_lineage", "order_logistics_observation", "order_saga_link", "scoped_command_receipt", "order_csv_export_scope", "customer_addresses","customer_consents","social_bindings","cart_items", "order_line_stock_snapshot", "cart_ownership", "order_ownership")) jdbc.execute("DROP TABLE IF EXISTS `"+dependent+"`");
        for (String table : jdbc.queryForList("SHOW TABLES",String.class)) jdbc.execute("DROP TABLE `"+table.replace("`","``")+"`");
        composer = new ApplicationMigrationComposer(new ApplicationMigrationManifest(new ClassPathResource("engagement-application-schema-fixture.yaml")));
        composer.migrate("commerce",dataSource);
    }

    @Test void actualFiveEntityMappingsValidateAndNewTablesHaveNoBusinessSeeds() {
        var factory = factory();
        try {
            for (Class<?> type : List.of(Campaign.class,Subscription.class,Fapiao.class,Notification.class,NotificationTemplate.class)) assertNotNull(factory.getObject().getMetamodel().entity(type));
            for (String table : List.of("campaigns","subscriptions","fapiaos","notifications","notification_templates")) assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class));
            assertEquals(36,jdbc.queryForObject("SELECT COUNT(*) FROM ce_schema_history",Integer.class));
            assertEquals(5,jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('campaigns','subscriptions','fapiaos','notifications','notification_templates') AND COLUMN_NAME='version' AND IS_NULLABLE='NO' AND COLUMN_DEFAULT='0'",Integer.class));
        } finally {factory.destroy();}
    }

    @Test void decimalSchedulesAndUnissuedUnsentFactsRoundTripWithoutProviderCalls() {
        var factory = factory();
        try {
            var em = factory.getObject().createEntityManager();
            try {
                em.getTransaction().begin();
                LocalDateTime time = LocalDateTime.of(2026,1,1,0,0,0,123456000);
                Campaign campaign = new Campaign(); campaign.setCampaignNo("SCHEMA-CAMPAIGN"); campaign.setName("fixture campaign"); campaign.setType("FIXTURE");
                campaign.setStartAt(time); campaign.setEndAt(time.plusYears(1)); campaign.setDiscountValue(new BigDecimal("12.34")); campaign.setStatus("DRAFT"); em.persist(campaign);
                Subscription subscription = new Subscription(); subscription.setSubscriptionNo("SCHEMA-SUBSCRIPTION"); subscription.setCustomerId("external-customer-fixture");
                subscription.setPlanCode("FIXTURE-PLAN"); subscription.setPlanName("fixture plan"); subscription.setBillingCycle("FIXTURE"); subscription.setAmount(new BigDecimal("99.99"));
                subscription.setStartedAt(time); subscription.setNextBillingAt(time.plusMonths(1)); subscription.setAutoRenew(false); subscription.setStatus("PAUSED"); em.persist(subscription);
                Fapiao invoice = new Fapiao(); invoice.setFapiaoNo("SCHEMA-FAPIAO"); invoice.setOrderNo("EXTERNAL-ORDER-REF"); invoice.setCustomerId("external-customer-fixture");
                invoice.setType("FIXTURE"); invoice.setTitle("fixture request"); invoice.setAmount(new BigDecimal("1234.56")); invoice.setProvider("FIXTURE"); invoice.setStatus("PENDING"); em.persist(invoice);
                Notification notification = new Notification(); notification.setNotificationNo("SCHEMA-NOTIFICATION"); notification.setChannel("FIXTURE"); notification.setRecipient("fixture-recipient");
                notification.setContent("fixture content"); notification.setVariablesJson("{\"fixture\":true}"); notification.setStatus("QUEUED"); em.persist(notification);
                NotificationTemplate template = new NotificationTemplate(); template.setTemplateCode("FIXTURE-TEMPLATE"); template.setContent("fixture template"); template.setActive(false); em.persist(template);
                em.getTransaction().commit(); em.clear();
                Campaign storedCampaign = em.find(Campaign.class,campaign.getId()); assertEquals(new BigDecimal("12.34"),storedCampaign.getDiscountValue()); assertEquals(time,storedCampaign.getStartAt()); assertNull(storedCampaign.getMinOrderAmount());
                Subscription storedSubscription = em.find(Subscription.class,subscription.getId()); assertEquals(new BigDecimal("99.99"),storedSubscription.getAmount()); assertEquals(time.plusMonths(1),storedSubscription.getNextBillingAt()); assertFalse(storedSubscription.getAutoRenew());
                Fapiao storedInvoice = em.find(Fapiao.class,invoice.getId()); assertEquals(new BigDecimal("1234.56"),storedInvoice.getAmount()); assertNull(storedInvoice.getIssuedAt()); assertNull(storedInvoice.getExternalSerialNo()); assertNull(storedInvoice.getExternalPdfUrl());
                Notification storedNotification = em.find(Notification.class,notification.getId()); assertNull(storedNotification.getSentAt()); assertNull(storedNotification.getDeliveredAt()); assertNull(storedNotification.getExternalMessageId()); assertEquals(notification.getVariablesJson(),storedNotification.getVariablesJson());
                assertFalse(em.find(NotificationTemplate.class,template.getId()).isActive());
                for (var entity : List.of(storedCampaign,storedSubscription,storedInvoice,storedNotification,em.find(NotificationTemplate.class,template.getId()))) assertEquals(0L,entity.getVersion());
            } finally {if(em.getTransaction().isActive())em.getTransaction().rollback();em.close();}
            assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update("INSERT INTO campaigns(campaign_no,name,type,start_at,end_at,usage_count,channel,priority,status) VALUES('SCHEMA-CAMPAIGN','duplicate','FIXTURE','2026-01-01','2027-01-01',0,'FIXTURE',0,'DRAFT')"));
            assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update("INSERT INTO subscriptions(subscription_no,customer_id,plan_code,plan_name,billing_cycle,amount,currency,started_at,max_pauses,pause_count,auto_renew,status) VALUES('SCHEMA-SUBSCRIPTION','fixture','FIXTURE','fixture','FIXTURE',1.23,'CNY','2026-01-01',0,0,0,'PAUSED')"));
            assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update("INSERT INTO fapiaos(fapiao_no,order_no,customer_id,type,title,amount,provider,status) VALUES('SCHEMA-FAPIAO','fixture','fixture','FIXTURE','fixture',1.23,'FIXTURE','PENDING')"));
            assertThrows(org.springframework.dao.DuplicateKeyException.class,()->jdbc.update("INSERT INTO notifications(notification_no,channel,recipient,retry_count,max_retries,status) VALUES('SCHEMA-NOTIFICATION','FIXTURE','fixture',0,3,'QUEUED')"));
            var records = jdbc.queryForList("SELECT * FROM fapiaos ORDER BY id"); var messages = jdbc.queryForList("SELECT * FROM notifications ORDER BY id");
            composer.migrate("commerce",dataSource);
            assertEquals(records,jdbc.queryForList("SELECT * FROM fapiaos ORDER BY id")); assertEquals(messages,jdbc.queryForList("SELECT * FROM notifications ORDER BY id"));
        } finally {factory.destroy();}
    }

    private LocalContainerEntityManagerFactoryBean factory() {
        var factory = new LocalContainerEntityManagerFactoryBean(); factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.deepcommerce.campaign.domain.entity","com.deepcommerce.subscription.domain.entity","com.deepcommerce.fapiao.domain.entity","com.deepcommerce.notification.domain.entity",
                "com.deepcommerce.platform.idempotency","com.deepcommerce.platform.outbox","com.deepcommerce.platform.consumer","com.deepcommerce.platform.dlq");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.dialect","org.hibernate.dialect.MySQLDialect","hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();return factory;
    }
}
