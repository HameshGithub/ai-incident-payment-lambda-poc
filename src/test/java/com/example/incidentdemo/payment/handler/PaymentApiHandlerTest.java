package com.example.incidentdemo.payment.handler;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.example.incidentdemo.payment.config.BuildInfo;
import com.example.incidentdemo.payment.model.PaymentResponse;
import com.example.incidentdemo.payment.service.PaymentService;
import com.example.incidentdemo.payment.util.JsonSupport;
import com.example.incidentdemo.payment.validation.PaymentRequestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class PaymentApiHandlerTest {
    private static final BuildInfo BUILD_INFO = new BuildInfo("v1.0.0", "abc123");
    private static final String VALID_BODY = """
            {
              "transactionId": "TX123",
              "customerId": "DEMO-C001",
              "accountNumber": "DEMO-ACCOUNT-001",
              "amount": 100.00,
              "reference": "DEMO-ORDER-100"
            }
            """;

    private final Logger logger = (Logger) LoggerFactory.getLogger("com.example.incidentdemo.payment.util.StructuredLogger");
    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();

    @BeforeEach
    void attachLogAppender() {
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void detachLogAppender() {
        logger.detachAppender(logAppender);
        logAppender.stop();
    }

    @Test
    void validV2RequestReturnsProxyResponseEnvelope() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event(VALID_BODY), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 200);
        assertEquals("TX123", body.get("transactionId").asText());
        assertEquals("ACCEPTED", body.get("status").asText());
        assertEquals("v1.0.0", body.get("version").asText());
        assertEquals("abc123", body.get("commitSha").asText());
    }

    @Test
    void missingAccountNumberIsValidInV100() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX124","customerId":"DEMO-C001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 200);
        assertEquals("TX124", body.get("transactionId").asText());
        assertEquals("ACCEPTED", body.get("status").asText());
    }

    @Test
    void blankCustomerIdReturnsStructuredValidationErrorAndSafeLog() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX123","customerId":"  ","accountNumber":"SECRET-ACCOUNT","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());
        String logMessage = logMessages();

        assertEnvelope(response, 400);
        assertEquals("TX123", body.get("transactionId").asText());
        assertEquals("ValidationException", body.get("exceptionType").asText());
        assertEquals("customerId", body.get("field").asText());
        assertEquals("Validation error: customerId is mandatory", body.get("message").asText());
        assertTrue(logMessage.contains("\"transactionId\":\"TX123\""));
        assertTrue(logMessage.contains("\"exceptionType\":\"ValidationException\""));
        assertTrue(logMessage.contains("Validation error: customerId is mandatory"));
        assertFalse(logMessage.contains("SECRET-ACCOUNT"));
        assertFalse(logMessage.contains("DEMO-C001"));
    }

    @Test
    void missingTransactionIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"customerId":"DEMO-C001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("transactionId", body.get("field").asText());
    }

    @Test
    void blankTransactionIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":" ","customerId":"DEMO-C001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("transactionId", body.get("field").asText());
    }

    @Test
    void missingCustomerIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX128","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("customerId", body.get("field").asText());
    }

    @Test
    void missingAmountReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX125","customerId":"DEMO-C001"}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("amount", body.get("field").asText());
    }

    @Test
    void nonPositiveAmountReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX126","customerId":"DEMO-C001","amount":0}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("amount", body.get("field").asText());
        assertEquals("Validation error: amount must be positive", body.get("message").asText());
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("{broken"), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("MalformedRequestException", body.get("exceptionType").asText());
        assertEquals("Malformed JSON request body", body.get("message").asText());
    }

    @Test
    void nullJsonBodyReturns400() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("null"), null);

        assertEnvelope(response, 400);
    }

    @Test
    void base64EncodedV2BodyIsDecoded() throws Exception {
        String encodedBody = Base64.getEncoder().encodeToString(
                "{\"transactionId\":\"TX127\",\"customerId\":\"DEMO-C001\",\"amount\":5}".getBytes());
        APIGatewayV2HTTPResponse response = handler().handleRequest(event(encodedBody, true), null);

        assertEnvelope(response, 200);
    }

    @Test
    void unexpectedServiceFailureReturnsSafe500() throws Exception {
        PaymentService failingService = mock(PaymentService.class);
        doThrow(new IllegalArgumentException("SECRET-FAILURE-DETAILS")).when(failingService).process(any());
        PaymentApiHandler handler = new PaymentApiHandler(BUILD_INFO, new PaymentRequestValidator(), failingService);

        APIGatewayV2HTTPResponse response = handler.handleRequest(event(VALID_BODY), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 500);
        assertEquals("An unexpected error occurred", body.get("message").asText());
        assertFalse(response.getBody().contains("SECRET-FAILURE-DETAILS"));
        assertTrue(logMessages().contains("\"exceptionType\":\"IllegalArgumentException\""));
        assertFalse(logMessages().contains("SECRET-FAILURE-DETAILS"));
    }

    @Test
    void versionRouteReturnsRunningBuildInfo() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(versionEvent(), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 200);
        assertEquals("v1.0.0", body.get("version").asText());
        assertEquals("abc123", body.get("commitSha").asText());
    }

    private PaymentApiHandler handler() {
        return new PaymentApiHandler(BUILD_INFO, new PaymentRequestValidator());
    }

    private APIGatewayV2HTTPEvent event(String body) throws Exception {
        return event(body, false);
    }

    private APIGatewayV2HTTPEvent event(String body, boolean base64Encoded) throws Exception {
        String payload = """
                {
                  "version":"2.0",
                  "routeKey":"POST /payments",
                  "rawPath":"/payments",
                  "rawQueryString":"",
                  "headers":{"content-type":"application/json"},
                  "requestContext":{"http":{"method":"POST","path":"/payments","protocol":"HTTP/1.1"}},
                  "body":%s,
                  "isBase64Encoded":%s
                }
                """.formatted(JsonSupport.mapper().writeValueAsString(body), base64Encoded);
        return JsonSupport.mapper().readValue(payload, APIGatewayV2HTTPEvent.class);
    }

    private APIGatewayV2HTTPEvent versionEvent() throws Exception {
        return JsonSupport.mapper().readValue("""
                {
                  "version":"2.0",
                  "routeKey":"GET /internal/version",
                  "rawPath":"/internal/version",
                  "rawQueryString":"",
                  "requestContext":{"http":{"method":"GET","path":"/internal/version","protocol":"HTTP/1.1"}}
                }
                """, APIGatewayV2HTTPEvent.class);
    }

    private void assertEnvelope(APIGatewayV2HTTPResponse response, int statusCode) {
        assertEquals(statusCode, response.getStatusCode());
        assertEquals("application/json", response.getHeaders().get("content-type"));
        assertFalse(response.getIsBase64Encoded());
        assertTrue(response.getBody().startsWith("{"));
    }

    private String logMessages() {
        List<String> messages = logAppender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
        return String.join("\n", messages);
    }
}
