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
import java.util.List;

@Configuration(proxyBeanMethods = false)
@Profile("commerce-api")
@ConditionalOnProperty(prefix = "ce.identity.commerce", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(CommerceIdentityConfiguration.TrustSettings.class)
class CommerceIdentityConfiguration {
    @ConfigurationProperties("ce.identity.commerce")
    public record TrustSettings(List<Authority> authorities) {
    }

    public record Authority(String tenant, Kind kind, String issuer, String audience,
                            Path publicJwksFile, String verifierUrl) {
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
