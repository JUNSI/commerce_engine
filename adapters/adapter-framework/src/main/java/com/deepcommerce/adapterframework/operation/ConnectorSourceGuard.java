package com.deepcommerce.adapterframework.operation;

import org.springframework.core.env.Environment;
import java.util.Arrays;

public final class ConnectorSourceGuard {
    private ConnectorSourceGuard() { }

    public static boolean allowed(OperationSource source, Environment environment) {
        if (source == OperationSource.REAL || source == OperationSource.CACHE) return true;
        // Explicit opt-in plus exclusively test/fixture profiles. No profile means production-safe defaults.
        String[] profiles = environment.getActiveProfiles();
        return profiles.length > 0
                && Arrays.stream(profiles).allMatch(profile -> profile.equals("test") || profile.equals("connector-fixture"))
                && Boolean.parseBoolean(environment.getProperty("ce.adapters.allow-fixtures", "false"));
    }
}
