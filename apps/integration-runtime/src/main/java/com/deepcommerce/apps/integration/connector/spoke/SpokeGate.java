package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Fail-closed gate for external spoke calls. A spoke configured for live mode must have
 * both an endpoint and a non-secret credential reference; otherwise calls are rejected
 * with {@link DcErrorCode#DEPENDENCY_UNAVAILABLE} (HTTP 503 semantics) instead of silently
 * falling back to simulation. Disabled/simulated spokes pass through untouched so the
 * existing explicitly-marked simulation paths keep working.
 */
@Component
@RequiredArgsConstructor
public class SpokeGate {

    private final SpokeReadinessService readinessService;

    public void requireLive(String key) {
        SpokeReadinessService.SpokeSettings settings = readinessService.settings(key);
        if (!"live".equals(settings.mode())) {
            return;
        }
        List<String> missing = new ArrayList<>();
        if (!settings.endpointConfigured()) {
            missing.add("endpoint (ce.spokes." + settings.key() + ".endpoint)");
        }
        if (!settings.credentialConfigured()) {
            missing.add("credential-ref (ce.spokes." + settings.key()
                + ".credential-ref, expected a non-empty env:/config:/secret: reference)");
        }
        if (!settings.transportWired()) {
            missing.add("live transport (ce.spokes." + settings.key()
                + ".transport-wired=false; no live transport is wired yet, simulated results must not impersonate live)");
        }
        if (!missing.isEmpty()) {
            throw new DcException(DcErrorCode.DEPENDENCY_UNAVAILABLE,
                "Spoke '" + settings.key() + "' is configured for live mode but is not ready: missing "
                    + String.join(" and ", missing)
                    + "; fail-closed, refusing to substitute simulated results for live calls");
        }
    }
}
