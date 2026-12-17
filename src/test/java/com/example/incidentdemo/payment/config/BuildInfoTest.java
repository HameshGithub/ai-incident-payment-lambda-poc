package com.example.incidentdemo.payment.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BuildInfoTest {
    @Test
    void reportsUnknownWhenMetadataIsNotAvailable() {
        assertEquals(new BuildInfo("unknown", "unknown"), BuildInfo.from(Map.of(), null, null));
    }

    @Test
    void environmentMetadataOverridesManifestMetadata() {
        BuildInfo buildInfo = BuildInfo.from(
                Map.of("PAYMENT_API_VERSION", "v1.0.0", "GIT_COMMIT_SHA", "abc123"),
                "manifest-version",
                "manifest-sha");

        assertEquals(new BuildInfo("v1.0.0", "abc123"), buildInfo);
    }

    @Test
    void manifestMetadataIsUsedWhenEnvironmentIsNotSet() {
        assertEquals(
                new BuildInfo("1.0.0", "def456"),
                BuildInfo.from(Map.of(), "1.0.0", "def456"));
    }
}
