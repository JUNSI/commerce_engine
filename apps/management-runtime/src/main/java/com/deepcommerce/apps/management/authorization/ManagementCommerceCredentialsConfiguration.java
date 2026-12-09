package com.deepcommerce.apps.management.authorization;

import com.deepcommerce.apps.management.orders.CommerceOrderReadCredentials;
import com.deepcommerce.apps.management.orders.PaymentOrderReadCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportDownloadCredentials;
import com.deepcommerce.apps.management.reporting.CommerceExportServiceCredentials;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.platform.ownership.TransactionScope.MaisonId;
import com.deepcommerce.platform.ownership.TransactionScope.MarketId;
import com.deepcommerce.platform.ownership.TransactionScope.SellingLegalEntityId;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.BindHandler;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Capability-specific references to deployment-rotated Commerce service tokens. */
@Configuration(proxyBeanMethods = false)
class ManagementCommerceCredentialsConfiguration {
    private static final Logger log = LoggerFactory.getLogger(ManagementCommerceCredentialsConfiguration.class);
    private static final String PREFIX = "ce.management.commerce-credentials.";
    private static final String READ = PREFIX + "order-read";
    private static final String METADATA = PREFIX + "export-metadata";
    private static final String DOWNLOAD = PREFIX + "export-download";
    private static final String PAYMENT_READ = "ce.management.payment-credentials.order-read";

    @Bean
    @ConditionalOnProperty(prefix = READ, name = "enabled", havingValue = "true")
    CommerceOrderReadCredentials mountedOrderReadCredentials(Environment environment) {
        return load(environment, READ)::authorization;
    }

    @Bean
    @ConditionalOnProperty(prefix = PAYMENT_READ, name = "enabled", havingValue = "true")
    PaymentOrderReadCredentials mountedPaymentOrderReadCredentials(Environment environment) {
        return load(environment, PAYMENT_READ)::authorization;
    }

    @Bean
    @ConditionalOnProperty(prefix = METADATA, name = "enabled", havingValue = "true")
    CommerceExportServiceCredentials mountedExportMetadataCredentials(Environment environment) {
        return load(environment, METADATA)::authorization;
    }

    @Bean
    @ConditionalOnProperty(prefix = DOWNLOAD, name = "enabled", havingValue = "true")
    CommerceExportDownloadCredentials mountedExportDownloadCredentials(Environment environment) {
        return load(environment, DOWNLOAD)::authorization;
    }

    private static ScopedCommerceCredentialFiles load(Environment environment, String prefix) {
        try {
            var handler = new NoUnboundElementsBindHandler(BindHandler.DEFAULT);
            var bindings = Binder.get(environment).bind(prefix + ".bindings", Bindable.listOf(Binding.class), handler)
                    .orElseGet(List::of);
            var files = new HashMap<TransactionScope, Path>();
            for (Binding binding : bindings) {
                if (binding == null || files.putIfAbsent(binding.scope(), binding.absoluteFile()) != null) {
                    throw new IllegalArgumentException("Incomplete or duplicate Commerce credential binding");
                }
            }
            if (!files.isEmpty()) {
                return new ScopedCommerceCredentialFiles(files);
            }
        } catch (BindException | IllegalArgumentException invalid) {
            // Ignore the whole table so a bad deployment cannot leave partial bindings active.
        }
        log.warn("Management Commerce credential source {} is unavailable due to missing or invalid bindings", prefix);
        return new ScopedCommerceCredentialFiles(Map.of());
    }

    record Binding(String tenant, String maison, String market, String seller, Path tokenFile) {
        TransactionScope scope() {
            return new TransactionScope(new TenantId(identifier(tenant)), new MaisonId(identifier(maison)),
                    new MarketId(identifier(market)), new SellingLegalEntityId(identifier(seller)));
        }

        Path absoluteFile() {
            if (tokenFile == null || !tokenFile.isAbsolute()) {
                throw new IllegalArgumentException("Commerce credential file must be an absolute path");
            }
            return tokenFile;
        }

        private static String identifier(String value) {
            if (value == null || value.equals("*") || value.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("An exact Commerce credential scope is required");
            }
            return value;
        }
    }
}
