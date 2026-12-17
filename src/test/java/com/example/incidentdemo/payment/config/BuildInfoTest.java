package com.example.incidentdemo.payment.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BuildInfoTest {
    @Test
    void reportsUnknownWhenMetadataIsNotAvailable() {
        assertEquals(new BuildInfo("unknown", "unknown"), BuildInfo.from(Map.of()));
    }

    @Test
    void readsAndTrimsEnvironmentMetadata() {
        BuildInfo buildInfo = BuildInfo.from(
                Map.of("APP_VERSION", " v1.0.0 ", "GIT_COMMIT_SHA", " test-commit-id "));

        assertEquals(new BuildInfo("v1.0.0", "test-commit-id"), buildInfo);
    }

    @Test
    void blankValuesAndOldVariableAreNotConsideredDeploymentMetadata() {
        assertEquals(
                new BuildInfo("unknown", "unknown"),
                BuildInfo.from(Map.of("APP_VERSION", " ", "GIT_COMMIT_SHA", "", "PAYMENT_API_VERSION", "v1.0.0")));
    }

    @Test
    void absentValuesAreHandledIndependently() {
        assertEquals(new BuildInfo("v1.0.0", "unknown"), BuildInfo.from(Map.of("APP_VERSION", "v1.0.0")));
        assertEquals(new BuildInfo("unknown", "test-commit-id"), BuildInfo.from(Map.of("GIT_COMMIT_SHA", "test-commit-id")));
    }
}
