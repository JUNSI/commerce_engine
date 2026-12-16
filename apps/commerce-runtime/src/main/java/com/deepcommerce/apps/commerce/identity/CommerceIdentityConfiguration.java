package com.deepcommerce.apps.commerce.identity;

import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.Kind;
import com.deepcommerce.platform.ownership.TransactionScope.TenantId;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.nio.file.Path;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.WriteOperation;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import com.deepcommerce.platform.ownership.TransactionScope;
import com.deepcommerce.apps.commerce.identity.CommerceIdentityVerifier.ReadOperation;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.identity.commerce", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(CommerceIdentityConfiguration.TrustSettings.class)
class CommerceIdentityConfiguration {
    @ConfigurationProperties("ce.identity.commerce")
    public record TrustSettings(List<Authority> authorities) {
    }

    public record Read(String subject, ReadOperation operation, String maison, String market, String sellingEntity) {}

    public record Write(String subject, WriteOperation operation, String maison, String market,
                        String sellingEntity, Long customerId) {}

    public record Authority(String tenant, Kind kind, String issuer, String audience,
                            Path publicJwksFile, String verifierUrl, List<Read> reads, List<Write> writes) {
        Set<CommerceIdentitySource.WriteGrant> writeGrants() {
            if (writes == null) return Set.of();
            return writes.stream().map(write -> new CommerceIdentitySource.WriteGrant(write.subject(), write.operation(),
                    TransactionScope.builder().tenantId(tenant).maisonId(write.maison()).marketId(write.market())
                            .sellingEntityId(write.sellingEntity()).build(), write.customerId()))
                    .collect(Collectors.toUnmodifiableSet());
        }

        Set<CommerceIdentitySource.ReadGrant> grants() {
            if (reads == null) return Set.of();
            return reads.stream().map(read -> new CommerceIdentitySource.ReadGrant(read.subject(), read.operation(),
                    TransactionScope.builder().tenantId(tenant).maisonId(read.maison()).marketId(read.market())
                            .sellingEntityId(read.sellingEntity()).build())).collect(Collectors.toUnmodifiableSet());
        }

        TenantId tenantId() {
            return new TenantId(tenant);
        }
    }

    @Bean
    CommerceIdentitySource configuredCommerceIdentities(TrustSettings settings, Environment environment,
            ObjectMapper mapper) {
        return new ConfiguredCommerceIdentitySource(settings.authorities(), environment, mapper);
    }
}
