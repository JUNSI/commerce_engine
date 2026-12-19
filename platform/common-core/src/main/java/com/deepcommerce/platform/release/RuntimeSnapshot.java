package com.deepcommerce.platform.release;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** The verified bytes are application-local. A complete bundle alone conveys no activation authority. */
public final class RuntimeSnapshot {
    private final ReleaseManifest manifest;
    private final byte[] configuration;
    private final byte[] rules;
    private final byte[] workflow;
    private final byte[] connectorCompatibility;

    public RuntimeSnapshot(ReleaseManifest manifest, byte[] configuration, byte[] rules,
                           byte[] workflow, byte[] connectorCompatibility) {
        this.manifest = Objects.requireNonNull(manifest);
        var parts = manifest.components();
        this.configuration = verified(configuration, parts.configuration());
        this.rules = verified(rules, parts.rules());
        this.workflow = verified(workflow, parts.workflow());
        this.connectorCompatibility = verified(connectorCompatibility, parts.connectorCompatibility());
    }

    private static byte[] verified(byte[] data, String expected) {
        if (data == null || data.length == 0) throw new IllegalArgumentException("Missing policy component");
        byte[] copy = data.clone();
        try {
            if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(copy)).equals(expected)) {
                throw new SecurityException("Policy component digest mismatch");
            }
            return copy;
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public ReleaseManifest manifest() { return manifest; }
    public byte[] configuration() { return configuration.clone(); }
    public byte[] rules() { return rules.clone(); }
    public byte[] workflow() { return workflow.clone(); }
    public byte[] connectorCompatibility() { return connectorCompatibility.clone(); }
}
