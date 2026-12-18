package com.example.incidentdemo.payment.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.example.incidentdemo.payment.config.BuildInfo;
import com.example.incidentdemo.payment.service.PaymentService;
import com.example.incidentdemo.payment.util.JsonSupport;
import com.example.incidentdemo.payment.validation.PaymentRequestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PaymentApiHandlerTest {
    private static final BuildInfo BUILD_INFO = new BuildInfo("v1.1.0", "abc123");
    private static final String VALID_BODY = """
            {
              "transactionId": "TX123",
              "customerId": "DEMO-C001",
              "accountNumber": "DEMO-ACCOUNT-001",
              "amount": 100.00,
              "reference": "DEMO-ORDER-100"
            }
            """;

    private final LoggerContext loggerContext = (LoggerContext) LogManager.getContext(false);
    private final Configuration configuration = loggerContext.getConfiguration();
    private final LoggerConfig rootLogger = configuration.getRootLogger();
    private final Level previousLevel = rootLogger.getLevel();
    private final CaptureAppender logAppender = new CaptureAppender();

    @BeforeEach
    void attachLogAppender() {
        logAppender.start();
        rootLogger.addAppender(logAppender, Level.ALL, null);
        rootLogger.setLevel(Level.INFO);
        loggerContext.updateLoggers();
    }

    @AfterEach
    void detachLogAppender() {
        rootLogger.removeAppender(logAppender.getName());
        rootLogger.setLevel(previousLevel);
        loggerContext.updateLoggers();
        logAppender.stop();
    }

    @Test
    void validV2RequestReturnsProxyResponseEnvelope() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event(VALID_BODY), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 200);
        assertEquals("TX123", body.get("transactionId").asText());
        assertEquals("ACCEPTED", body.get("status").asText());
        assertEquals("v1.1.0", body.get("version").asText());
        assertEquals("abc123", body.get("commitSha").asText());
        String logs = logMessages();
        assertTrue(logs.contains("payment request parsed"));
        assertTrue(logs.contains("calling PaymentService.process"));
        assertTrue(logs.contains("processing simulated payment"));
        assertTrue(logs.contains("returning HTTP response"));
        String requestLog = recordOfEvent("payment request parsed").message().split("request=", 2)[1];
        JsonNode requestSummary = JsonSupport.mapper().readTree(requestLog);
        assertEquals("TX123", requestSummary.path("transactionId").asText());
        assertTrue(requestSummary.path("customerIdProvided").asBoolean());
        assertTrue(requestSummary.path("accountNumberProvided").asBoolean());
        String responseLog = recordOfEvent("response: HTTP response").message().split("body=", 2)[1];
        JsonNode responseSummary = JsonSupport.mapper().readTree(responseLog);
        assertEquals("TX123", responseSummary.path("transactionId").asText());
        assertEquals("ACCEPTED", responseSummary.path("status").asText());
        assertEquals("v1.1.0", responseSummary.path("version").asText());
        assertEquals(Level.INFO, levelOfEvent("validating payment request"));
        assertEquals(Level.INFO, levelOfEvent("payment request validation passed"));
        assertEquals(PaymentApiHandler.class.getName(), recordOfEvent("payment request parsed").loggerName());
        assertEquals(PaymentRequestValidator.class.getName(), recordOfEvent("validating payment request").loggerName());
        assertEquals(PaymentService.class.getName(), recordOfEvent("processing simulated payment").loggerName());
        assertEquals(Level.INFO, levelOfEvent("payment request parsed"));
        assertEquals(Level.INFO, levelOfEvent("returning HTTP response"));
        assertFalse(logs.contains("DEMO-C001"));
        assertFalse(logs.contains("DEMO-ACCOUNT-001"));
        assertFalse(logs.contains("DEMO-ORDER-100"));
    }

    @Test
    void missingAccountNumberReturnsStructuredValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX124","customerId":"DEMO-C001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("TX124", body.get("transactionId").asText());
        assertEquals("ValidationException", body.get("exceptionType").asText());
        assertEquals("accountNumber", body.get("field").asText());
        assertEquals("Validation error: accountNumber is mandatory", body.get("message").asText());
        assertEquals("v1.1.0", body.get("version").asText());
        assertEquals(BUILD_INFO.commitSha(), body.get("commitSha").asText());
        assertFalse(logMessages().contains("DEMO-ACCOUNT-001"));
    }

    @Test
    void nullAccountNumberReturnsStructuredValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX129","customerId":"DEMO-C001","accountNumber":null,"amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("accountNumber", body.get("field").asText());
        assertEquals("Validation error: accountNumber is mandatory", body.get("message").asText());
    }

    @Test
    void emptyAccountNumberReturnsStructuredValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX130","customerId":"DEMO-C001","accountNumber":"","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("accountNumber", body.get("field").asText());
        assertEquals("Validation error: accountNumber is mandatory", body.get("message").asText());
    }

    @Test
    void whitespaceAccountNumberReturnsStructuredValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX131","customerId":"DEMO-C001","accountNumber":"   ","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("accountNumber", body.get("field").asText());
        assertEquals("Validation error: accountNumber is mandatory", body.get("message").asText());
        assertFalse(logMessages().contains("   "));
    }

    @Test
    void unknownMetadataIsReturnedWithoutFabricatedValues() throws Exception {
        PaymentApiHandler unknownHandler = new PaymentApiHandler(
                BuildInfo.from(java.util.Map.of()),
                new PaymentRequestValidator(BuildInfo.from(java.util.Map.of())));

        APIGatewayV2HTTPResponse success = unknownHandler.handleRequest(event(VALID_BODY), null);
        JsonNode successBody = JsonSupport.mapper().readTree(success.getBody());
        assertEquals("unknown", successBody.get("version").asText());
        assertEquals("unknown", successBody.get("commitSha").asText());

        APIGatewayV2HTTPResponse failure = unknownHandler.handleRequest(event("""
                {"transactionId":"TX132","customerId":"DEMO-C001","amount":100.00}
                """), null);
        JsonNode failureBody = JsonSupport.mapper().readTree(failure.getBody());
        assertEquals("unknown", failureBody.get("version").asText());
        assertEquals("unknown", failureBody.get("commitSha").asText());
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
        assertEquals("v1.1.0", body.get("version").asText());
        assertEquals(BUILD_INFO.commitSha(), body.get("commitSha").asText());
        assertEquals("TX123", recordOfEvent("Validation error: customerId is mandatory").transactionId());
        assertEquals("ValidationException", recordOfEvent("Validation error: customerId is mandatory").exceptionType());
        assertEquals("customerId", recordOfEvent("Validation error: customerId is mandatory").field());
        assertTrue(logMessage.contains("Validation error: customerId is mandatory"));
        JsonNode loggedResponse = JsonSupport.mapper().readTree(
                recordOfEvent("response: HTTP response").message().split("body=", 2)[1]);
        assertEquals("ValidationException", loggedResponse.path("exceptionType").asText());
        assertEquals("customerId", loggedResponse.path("field").asText());
        assertEquals("v1.1.0", loggedResponse.path("version").asText());
        assertEquals(BUILD_INFO.commitSha(), loggedResponse.path("commitSha").asText());
        assertEquals(Level.WARN, levelOfEvent("Validation error: customerId is mandatory"));
        assertEquals(Level.INFO, levelOfEvent("returning HTTP response"));
        assertFalse(logMessage.contains("SECRET-ACCOUNT"));
        assertFalse(logMessage.contains("DEMO-C001"));
    }

    @Test
    void missingTransactionIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"customerId":"DEMO-C001","accountNumber":"DEMO-ACCOUNT-001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("transactionId", body.get("field").asText());
        assertFalse(logMessages().contains("\"transactionId\":\" \""));
    }

    @Test
    void blankTransactionIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":" ","customerId":"DEMO-C001","accountNumber":"DEMO-ACCOUNT-001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("transactionId", body.get("field").asText());
    }

    @Test
    void missingCustomerIdReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX128","accountNumber":"DEMO-ACCOUNT-001","amount":100.00}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("customerId", body.get("field").asText());
    }

    @Test
    void missingAmountReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX125","customerId":"DEMO-C001","accountNumber":"DEMO-ACCOUNT-001"}
                """), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 400);
        assertEquals("amount", body.get("field").asText());
    }

    @Test
    void nonPositiveAmountReturnsValidationError() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("""
                {"transactionId":"TX126","customerId":"DEMO-C001","accountNumber":"DEMO-ACCOUNT-001","amount":0}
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
        assertFalse(logMessages().contains("{broken"));
        assertTrue(logMessages().contains("\"exceptionType\":\"MalformedRequestException\""));
    }

    @Test
    void nullJsonBodyReturns400() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(event("null"), null);

        assertEnvelope(response, 400);
    }

    @Test
    void base64EncodedV2BodyIsDecoded() throws Exception {
        String encodedBody = Base64.getEncoder().encodeToString(
                "{\"transactionId\":\"TX127\",\"customerId\":\"DEMO-C001\",\"accountNumber\":\"DEMO-ACCOUNT-001\",\"amount\":5}".getBytes());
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
        assertEquals("IllegalArgumentException", recordOfEvent("unexpected payment processing failure").exceptionType());
        assertTrue(logMessages().contains("\"exceptionType\":\"InternalServerError\""));
        assertEquals(Level.ERROR, levelOfEvent("unexpected payment processing failure"));
        assertEquals(Level.INFO, levelOfEvent("returning HTTP response"));
        assertFalse(logMessages().contains("SECRET-FAILURE-DETAILS"));
    }

    @Test
    void versionRouteReturnsRunningBuildInfo() throws Exception {
        APIGatewayV2HTTPResponse response = handler().handleRequest(versionEvent(), null);
        JsonNode body = JsonSupport.mapper().readTree(response.getBody());

        assertEnvelope(response, 200);
        assertEquals("v1.1.0", body.get("version").asText());
        assertEquals("abc123", body.get("commitSha").asText());
    }

    @Test
    void requestIdIsNotAddedAndTransactionContextDoesNotLeak() throws Exception {
        PaymentApiHandler handler = handler();
        Context context = mock(Context.class);
        when(context.getAwsRequestId()).thenReturn("request-123");

        handler.handleRequest(event(VALID_BODY), context);
        assertEquals(null, recordOfEvent("payment request parsed").requestId());
        assertEquals(null, recordOfEvent("validating payment request").requestId());
        assertEquals(null, recordOfEvent("processing simulated payment").requestId());
        assertEquals(null, recordOfEvent("returning HTTP response").requestId());
        assertEquals("TX123", recordOfEvent("processing simulated payment").transactionId());
        assertEquals("v1.1.0", recordOfEvent("processing simulated payment").version());
        assertEquals(BUILD_INFO.commitSha(), recordOfEvent("processing simulated payment").commitSha());
        assertEquals("payment-service", recordOfEvent("processing simulated payment").service());
        assertFalse(ThreadContext.containsKey("AWSRequestId"));
        assertFalse(ThreadContext.containsKey("transactionId"));

        logAppender.records.clear();
        handler.handleRequest(event(VALID_BODY), null);
        assertEquals(null, recordOfEvent("payment request parsed").requestId());
    }

    private PaymentApiHandler handler() {
        return new PaymentApiHandler(BUILD_INFO, new PaymentRequestValidator(BUILD_INFO));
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

    private void assertEnvelope(APIGatewayV2HTTPResponse response, int statusCode) throws Exception {
        assertEquals(statusCode, response.getStatusCode());
        assertEquals("application/json", response.getHeaders().get("content-type"));
        assertFalse(response.getIsBase64Encoded());
        assertTrue(response.getBody().startsWith("{"));
        assertTrue(JsonSupport.mapper().readTree(response.getBody()).isObject());
    }

    private String logMessages() {
        return logAppender.records.stream()
                .map(LogRecord::message)
                .reduce((first, second) -> first + "\n" + second)
                .orElse("");
    }

    private Level levelOfEvent(String eventName) {
        return recordOfEvent(eventName).level();
    }

    private LogRecord recordOfEvent(String eventName) {
        return logAppender.records.stream()
                .filter(record -> record.message().contains(eventName))
                .findFirst()
                .orElseThrow();
    }

    private static final class CaptureAppender extends AbstractAppender {
        private final CopyOnWriteArrayList<LogRecord> records = new CopyOnWriteArrayList<>();

        private CaptureAppender() {
            super("payment-test-capture", null, null, false, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            records.add(new LogRecord(event.getLevel(), event.getMessage().getFormattedMessage(),
                    event.getLoggerName(), event.getContextData().getValue("AWSRequestId"),
                    event.getContextData().getValue("transactionId"), event.getContextData().getValue("exceptionType"),
                    event.getContextData().getValue("field"), event.getContextData().getValue("version"),
                    event.getContextData().getValue("commitSha"), event.getContextData().getValue("service")));
        }
    }

    private record LogRecord(Level level, String message, String loggerName, String requestId,
                             String transactionId, String exceptionType, String field, String version,
                             String commitSha, String service) {
    }
}
