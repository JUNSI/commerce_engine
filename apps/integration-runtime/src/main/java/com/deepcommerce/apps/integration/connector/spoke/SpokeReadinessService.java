package com.deepcommerce.apps.integration.connector.spoke;

import com.deepcommerce.platform.error.DcErrorCode;
import com.deepcommerce.platform.error.DcException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Readiness view of the external spokes (oms/crm/ocp/carrier/fapiao/marketplace2).
 * Defaults are non-live: simulated spokes keep the existing explicitly-marked simulation
 * paths; disabled spokes are off. A live spoke is only ready when both an endpoint and a
 * non-secret credential reference (env:/config:/secret:) are configured; otherwise it is
 * fail-closed (see {@link SpokeGate}). No readiness state is ever fabricated.
 */
@Slf4j
@Service
public class SpokeReadinessService {

    public static final List<String> SPOKE_KEYS =
        List.of("oms", "crm", "ocp", "carrier", "fapiao", "marketplace2", "antifraud");
    private static final Set<String> MODES = Set.of("disabled", "simulated", "live");

    @Value("${ce.spokes.oms.mode:simulated}")
    private String omsMode;

    @Value("${ce.spokes.oms.endpoint:}")
    private String omsEndpoint;

    @Value("${ce.spokes.oms.credential-ref:}")
    private String omsCredentialRef;

    @Value("${ce.spokes.oms.transport-wired:false}")
    private boolean omsTransportWired;

    @Value("${ce.spokes.crm.mode:simulated}")
    private String crmMode;

    @Value("${ce.spokes.crm.endpoint:}")
    private String crmEndpoint;

    @Value("${ce.spokes.crm.credential-ref:}")
    private String crmCredentialRef;

    @Value("${ce.spokes.crm.transport-wired:false}")
    private boolean crmTransportWired;

    @Value("${ce.spokes.ocp.mode:disabled}")
    private String ocpMode;

    @Value("${ce.spokes.ocp.endpoint:}")
    private String ocpEndpoint;

    @Value("${ce.spokes.ocp.credential-ref:}")
    private String ocpCredentialRef;

    @Value("${ce.spokes.ocp.transport-wired:false}")
    private boolean ocpTransportWired;

    @Value("${ce.spokes.carrier.mode:simulated}")
    private String carrierMode;

    @Value("${ce.spokes.carrier.endpoint:}")
    private String carrierEndpoint;

    @Value("${ce.spokes.carrier.credential-ref:}")
    private String carrierCredentialRef;

    @Value("${ce.spokes.carrier.transport-wired:false}")
    private boolean carrierTransportWired;

    @Value("${ce.spokes.fapiao.mode:disabled}")
    private String fapiaoMode;

    @Value("${ce.spokes.fapiao.endpoint:}")
    private String fapiaoEndpoint;

    @Value("${ce.spokes.fapiao.credential-ref:}")
    private String fapiaoCredentialRef;

    @Value("${ce.spokes.fapiao.transport-wired:false}")
    private boolean fapiaoTransportWired;

    @Value("${ce.spokes.marketplace2.mode:disabled}")
    private String marketplace2Mode;

    @Value("${ce.spokes.marketplace2.endpoint:}")
    private String marketplace2Endpoint;

    @Value("${ce.spokes.marketplace2.credential-ref:}")
    private String marketplace2CredentialRef;

    @Value("${ce.spokes.marketplace2.transport-wired:false}")
    private boolean marketplace2TransportWired;

    @Value("${ce.spokes.antifraud.mode:simulated}")
    private String antifraudMode;

    @Value("${ce.spokes.antifraud.endpoint:}")
    private String antifraudEndpoint;

    @Value("${ce.spokes.antifraud.credential-ref:}")
    private String antifraudCredentialRef;

    @Value("${ce.spokes.antifraud.transport-wired:false}")
    private boolean antifraudTransportWired;

    /**
     * Per-spoke readiness rows: key, mode, enabled, endpointConfigured,
     * credentialConfigured, failClosed. Deployment-level configuration only;
     * no tenant data is exposed.
     */
    public List<Map<String, Object>> readiness() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SpokeSettings settings : allSettings()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", settings.key());
            row.put("mode", settings.mode());
            row.put("enabled", settings.enabled());
            row.put("endpointConfigured", settings.endpointConfigured());
            row.put("credentialConfigured", settings.credentialConfigured());
            row.put("failClosed", settings.failClosed());
            rows.add(row);
        }
        return rows;
    }

    /** Looks up one spoke's settings; unknown keys are rejected, never silently passed. */
    public SpokeSettings settings(String key) {
        String normalizedKey = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        for (SpokeSettings settings : allSettings()) {
            if (settings.key().equals(normalizedKey)) {
                return settings;
            }
        }
        throw new DcException(DcErrorCode.INVALID_REQUEST, "Unknown spoke key: " + key);
    }

    private List<SpokeSettings> allSettings() {
        return List.of(
            spoke("oms", omsMode, omsEndpoint, omsCredentialRef, omsTransportWired),
            spoke("crm", crmMode, crmEndpoint, crmCredentialRef, crmTransportWired),
            spoke("ocp", ocpMode, ocpEndpoint, ocpCredentialRef, ocpTransportWired),
            spoke("carrier", carrierMode, carrierEndpoint, carrierCredentialRef, carrierTransportWired),
            spoke("fapiao", fapiaoMode, fapiaoEndpoint, fapiaoCredentialRef, fapiaoTransportWired),
            spoke("marketplace2", marketplace2Mode, marketplace2Endpoint, marketplace2CredentialRef, marketplace2TransportWired),
            spoke("antifraud", antifraudMode, antifraudEndpoint, antifraudCredentialRef, antifraudTransportWired));
    }

    private SpokeSettings spoke(String key, String rawMode, String endpoint, String credentialRef, boolean transportWired) {
        String mode = rawMode == null ? "" : rawMode.trim().toLowerCase(Locale.ROOT);
        if (!MODES.contains(mode)) {
            if (!mode.isEmpty()) {
                log.warn("[SpokeReadiness] Unrecognized mode '{}' for spoke '{}'; treating as disabled (fail-safe)",
                    rawMode, key);
            }
            mode = "disabled";
        }
        return new SpokeSettings(key, mode, trimToNull(endpoint), trimToNull(credentialRef), transportWired);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** Normalized, non-secret spoke configuration snapshot. */
    public record SpokeSettings(String key, String mode, String endpoint, String credentialRef, boolean transportWired) {

        public boolean enabled() {
            return !"disabled".equals(mode);
        }

        public boolean endpointConfigured() {
            return endpoint != null && !endpoint.isBlank();
        }

        /** Credentials are accepted only as non-secret references (env:/config:/secret:). */
        public boolean credentialConfigured() {
            return credentialRef != null && !credentialRef.isBlank()
                && (credentialRef.startsWith("env:")
                    || credentialRef.startsWith("config:")
                    || credentialRef.startsWith("secret:"));
        }

        public boolean failClosed() {
            return "live".equals(mode) && (!endpointConfigured() || !credentialConfigured() || !transportWired);
        }
    }
}
