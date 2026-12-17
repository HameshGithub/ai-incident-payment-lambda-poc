package com.example.incidentdemo.payment.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

public record BuildInfo(String version, String commitSha) {
    private static final String UNKNOWN = "unknown";

    public static BuildInfo current() {
        Manifest manifest = readManifest();
        return from(
                System.getenv(),
                manifestValue(manifest, Attributes.Name.IMPLEMENTATION_VERSION),
                manifestValue(manifest, "Git-Commit-SHA"));
    }

    public static BuildInfo from(Map<String, String> environment, String manifestVersion, String manifestCommitSha) {
        return new BuildInfo(
                configuredValue(environment.get("PAYMENT_API_VERSION"), manifestVersion),
                configuredValue(environment.get("GIT_COMMIT_SHA"), manifestCommitSha));
    }

    private static String configuredValue(String configured, String manifestValue) {
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        if (manifestValue != null && !manifestValue.isBlank()) {
            return manifestValue;
        }
        return UNKNOWN;
    }

    private static Manifest readManifest() {
        try (InputStream input = BuildInfo.class.getClassLoader().getResourceAsStream("META-INF/MANIFEST.MF")) {
            return input == null ? null : new Manifest(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read build manifest", exception);
        }
    }

    private static String manifestValue(Manifest manifest, Attributes.Name name) {
        return manifest == null ? null : manifest.getMainAttributes().getValue(name);
    }

    private static String manifestValue(Manifest manifest, String name) {
        return manifest == null ? null : manifest.getMainAttributes().getValue(name);
    }
}
