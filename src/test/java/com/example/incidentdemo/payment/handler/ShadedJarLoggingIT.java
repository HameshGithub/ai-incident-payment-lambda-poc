package com.example.incidentdemo.payment.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShadedJarLoggingIT {
    @Test
    void shadedJarLogsLifecycleInTextAndJson() throws Exception {
        for (String format : new String[]{"TEXT", "JSON"}) {
            assertLogging(format, false);
            assertLogging(format, true);
        }
    }

    private void assertLogging(String format, boolean metadataSupplied) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classPath = Path.of("target", "ai-incident-payment-lambda-poc-1.1.0.jar")
                + File.pathSeparator + Path.of("target", "test-classes");
        ProcessBuilder builder = new ProcessBuilder(java, "-cp", classPath, ShadedJarLogProbe.class.getName())
                .redirectErrorStream(true);
        builder.environment().put("AWS_LAMBDA_LOG_FORMAT", format);
        builder.environment().put("AWS_LAMBDA_LOG_LEVEL", "INFO");
        builder.environment().remove("APP_VERSION");
        builder.environment().remove("GIT_COMMIT_SHA");
        if (metadataSupplied) {
            builder.environment().put("APP_VERSION", "v1.1.0");
            builder.environment().put("GIT_COMMIT_SHA", "test-commit-id");
        }
        Process process = builder.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, process.waitFor(), output);
        assertTrue(output.contains("RESPONSE_STATUS=200"), output);
        assertTrue(output.contains("INVALID_STATUS=400"), output);
        ObjectMapper mapper = new ObjectMapper();
        String expectedVersion = metadataSupplied ? "v1.1.0" : "unknown";
        String expectedCommit = metadataSupplied ? "test-commit-id" : "unknown";
        for (String prefix : new String[]{"SUCCESS_BODY=", "INVALID_BODY="}) {
            String body = output.lines().filter(line -> line.startsWith(prefix)).findFirst().orElseThrow();
            JsonNode json = mapper.readTree(body.substring(prefix.length()));
            assertEquals(expectedVersion, json.path("version").asText());
            assertEquals(expectedCommit, json.path("commitSha").asText());
            assertEquals("TX123", json.path("transactionId").asText());
        }
        for (String event : new String[]{"handleRequest: request received", "payment request parsed",
                "validating payment request", "payment request validation passed", "processing simulated payment",
                "returning HTTP response"}) {
            assertTrue(output.contains(event), format + ": missing " + event + "\n" + output);
        }
        assertFalse(output.contains("PRIVATE-CUSTOMER"), output);
        assertFalse(output.contains("PRIVATE-ACCOUNT"), output);
        assertFalse(output.contains("AWSRequestId"), output);
        assertFalse(output.contains("request-id-should-not-appear"), output);
        assertFalse(output.contains("No Log4j 2 configuration file found"), output);
        if ("JSON".equals(format)) {
            boolean foundSuccess = false;
            boolean foundFailure = false;
            for (String line : output.lines().filter(line -> line.startsWith("{")).toList()) {
                JsonNode log = mapper.readTree(line);
                boolean success = log.path("message").asText().contains("payment request validation passed");
                boolean failure = log.path("message").asText().contains("Validation error: customerId is mandatory");
                if (success || failure) {
                    assertEquals("payment-service", log.path("service").asText());
                    assertEquals("TX123", log.path("transactionId").asText());
                    assertEquals(expectedVersion, log.path("version").asText());
                    assertEquals(expectedCommit, log.path("commitSha").asText());
                    foundSuccess |= success;
                    foundFailure |= failure;
                }
            }
            assertTrue(foundSuccess, output);
            assertTrue(foundFailure, output);
        } else {
            String failure = output.lines()
                    .filter(line -> line.contains("Validation error: customerId is mandatory"))
                    .findFirst().orElseThrow();
            assertTrue(failure.contains("service=payment-service"), failure);
            assertTrue(failure.contains("transactionId=TX123"), failure);
            assertTrue(failure.contains("version=" + expectedVersion), failure);
            assertTrue(failure.contains("commitSha=" + expectedCommit), failure);
        }
    }
}
