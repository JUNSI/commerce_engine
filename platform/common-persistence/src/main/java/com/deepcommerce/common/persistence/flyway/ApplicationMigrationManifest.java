package com.deepcommerce.common.persistence.flyway;

import java.util.List;
import org.springframework.core.io.ClassPathResource;

/** Only reviewed application chains may be selected at startup. */
public final class ApplicationMigrationManifest {
    private final CanonicalMigrationManifest canonical = new CanonicalMigrationManifest();

    public void requireRuntimeReady(String application) {
        scripts(application);
    }

    String directory(String application) {
        return "commerce".equals(application) ? "db/ce-mysql/commerce" : "db/ce-application/" + application;
    }

    List<String> scripts(String application) {
        if (application == null || canonical.requiredFor(application).isEmpty()) {
            throw new IllegalStateException("No reviewed migration chain for " + application);
        }
        List<String> scripts = canonical.requiredFor(application);
        for (String script : scripts) {
            if (!new ClassPathResource(directory(application) + "/" + script).exists()) {
                throw new IllegalStateException("Missing migration for " + application + ": " + script);
            }
        }
        return scripts;
    }
}
