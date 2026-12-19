package com.deepcommerce.apps.management.configuration;

import com.deepcommerce.adminbff.infrastructure.security.VerifiedAdminIdentityClient;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnership;
import com.deepcommerce.configuration.domain.ownership.ConfigEntryOwnershipRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Additional ownership mapping is loaded only with the Management draft API. */
@Configuration(proxyBeanMethods = false)
@Profile("management-api & !management-worker")
@ConditionalOnProperty(prefix = "ce.configuration-drafts.http", name = "enabled", havingValue = "true")
@Import(VerifiedAdminIdentityClient.class)
@EntityScan(basePackageClasses = ConfigEntryOwnership.class)
@EnableJpaRepositories(basePackageClasses = ConfigEntryOwnershipRepository.class)
class ConfigurationDraftPersistence {}
