package com.deepcommerce.platform.release;

import com.deepcommerce.platform.ownership.ScopeIdentifier;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Content-addressed Management release. Only immutable references are distributed, never credentials. */
public record ReleaseManifest(Workspace workspace, String baseline, long draftId, long draftVersion,
                              String approval, String contentSha256, String validationSha256,
                              String groupRevision, Components components, String rollbackOf) {
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Workspace(String tenant, String maison) {
        public Workspace {
            if (!ScopeIdentifier.isTenant(tenant) || !ScopeIdentifier.isExact(maison)) {
                throw new IllegalArgumentException("Invalid release workspace");
            }
        }
    }

    public record Components(String configuration, String rules, String workflow, String connectorCompatibility) {
        public Components {
            digest(configuration);
            digest(rules);
            digest(workflow);
            digest(connectorCompatibility);
        }
    }

    public ReleaseManifest {
        Objects.requireNonNull(workspace);
        Objects.requireNonNull(components);
        if (draftId <= 0 || draftVersion < 0 || !ScopeIdentifier.isExact(approval) || approval.length() > 32) {
            throw new IllegalArgumentException("Invalid release approval");
        }
        if (baseline != null) digest(baseline);
        if (rollbackOf != null) {
            digest(rollbackOf);
            if (baseline == null || baseline.equals(rollbackOf)) throw new IllegalArgumentException("Invalid rollback");
        }
        digest(contentSha256);
        digest(validationSha256);
        digest(groupRevision);
    }

    public static void digest(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("SHA-256 required");
    }

    public byte[] encode() {
        try {
            return JSON.writeValueAsBytes(this);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot encode release manifest", e);
        }
    }

    public static ReleaseManifest decode(byte[] stored, String expected) {
        try {
            var manifest = JSON.readValue(stored, ReleaseManifest.class);
            if (!manifest.releaseId().equals(expected) || !java.util.Arrays.equals(stored, manifest.encode())) {
                throw new IllegalStateException("Release integrity check failed");
            }
            return manifest;
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Unreadable release manifest", e);
        }
    }

    public String releaseId() {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(encode()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
