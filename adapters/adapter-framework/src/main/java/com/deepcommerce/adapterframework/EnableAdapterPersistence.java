package com.deepcommerce.adapterframework;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Standalone adapter persistence only. Does not register vendor components or HTTP routes. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@EntityScan(basePackages = {"com.deepcommerce.adapterframework", "com.deepcommerce.platform"})
@EnableJpaRepositories(basePackages = {"com.deepcommerce.adapterframework", "com.deepcommerce.platform"})
@Import(AdapterMigrationGuard.class)
public @interface EnableAdapterPersistence {}
