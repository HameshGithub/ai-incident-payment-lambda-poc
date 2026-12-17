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
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            String classPath = Path.of("target", "ai-incident-payment-lambda-poc-1.0.0.jar")
                    + File.pathSeparator + Path.of("target", "test-classes");
            ProcessBuilder builder = new ProcessBuilder(java, "-cp", classPath, ShadedJarLogProbe.class.getName())
                    .redirectErrorStream(true);
            builder.environment().put("AWS_LAMBDA_LOG_FORMAT", format);
            builder.environment().put("AWS_LAMBDA_LOG_LEVEL", "INFO");
            Process process = builder.start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.waitFor(), output);
            assertTrue(output.contains("RESPONSE_STATUS=200"), output);
            for (String event : new String[]{"handleRequest: request received", "payment request parsed",
                    "validating payment request", "payment request validation passed", "processing simulated payment", "returning HTTP response"}) {
                assertTrue(output.contains(event), format + ": missing " + event + "\n" + output);
            }
            assertFalse(output.contains("PRIVATE-CUSTOMER"), output);
            assertFalse(output.contains("PRIVATE-ACCOUNT"), output);
            assertFalse(output.contains("No Log4j 2 configuration file found"), output);
            if ("JSON".equals(format)) {
                boolean foundValidation = false;
                ObjectMapper mapper = new ObjectMapper();
                for (String line : output.lines().filter(line -> line.startsWith("{")).toList()) {
                    JsonNode log = mapper.readTree(line);
                    if (log.path("message").asText().contains("validating payment request")) {
                        assertEquals("INFO", log.path("level").asText());
                        assertEquals("payment-service", log.path("service").asText());
                        assertEquals("TX123", log.path("transactionId").asText());
                        assertEquals("1.0.0", log.path("version").asText());
                        foundValidation = true;
                    }
                }
                assertTrue(foundValidation, output);
            }
        }
    }
}
