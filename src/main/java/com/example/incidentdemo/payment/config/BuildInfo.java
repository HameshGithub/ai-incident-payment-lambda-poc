package com.example.incidentdemo.payment.config;

import java.util.Map;

public record BuildInfo(String version, String commitSha) {
    private static final String UNKNOWN = "unknown";

    public static BuildInfo current() {
        return from(System.getenv());
    }

    public static BuildInfo from(Map<String, String> environment) {
        return new BuildInfo(
                configuredValue(environment.get("APP_VERSION")),
                configuredValue(environment.get("GIT_COMMIT_SHA")));
    }

    private static String configuredValue(String configured) {
        return configured == null || configured.isBlank() ? UNKNOWN : configured.strip();
    }
}
