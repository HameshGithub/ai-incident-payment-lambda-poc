package com.example.incidentdemo.payment.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import com.example.incidentdemo.payment.config.BuildInfo;
import com.example.incidentdemo.payment.exception.ValidationException;
import com.example.incidentdemo.payment.model.ApiError;
import com.example.incidentdemo.payment.model.PaymentRequest;
import com.example.incidentdemo.payment.model.PaymentResponse;
import com.example.incidentdemo.payment.service.PaymentService;
import com.example.incidentdemo.payment.util.JsonSupport;
import com.example.incidentdemo.payment.validation.PaymentRequestValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.ThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;

public class PaymentApiHandler implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {
    private static final Logger logger = LoggerFactory.getLogger(PaymentApiHandler.class);
    private static final Map<String, String> RESPONSE_HEADERS = Map.of("content-type", "application/json");
    private static final String INTERNAL_ERROR_JSON =
            "{\"transactionId\":null,\"exceptionType\":\"InternalServerError\",\"field\":null,\"message\":\"An unexpected error occurred\",\"version\":\"unknown\",\"commitSha\":\"unknown\"}";

    private final PaymentRequestValidator validator;
    private final PaymentService paymentService;
    private final BuildInfo buildInfo;

    public PaymentApiHandler() {
        this(BuildInfo.current());
    }

    private PaymentApiHandler(BuildInfo buildInfo) {
        this(buildInfo, new PaymentRequestValidator(buildInfo));
    }

    public PaymentApiHandler(BuildInfo buildInfo, PaymentRequestValidator validator) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.paymentService = new PaymentService(buildInfo);
        logger.info("PaymentApiHandler initialized");
    }

    public PaymentApiHandler(
            BuildInfo buildInfo,
            PaymentRequestValidator validator,
            PaymentService paymentService) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.paymentService = Objects.requireNonNull(paymentService, "paymentService");
        logger.info("PaymentApiHandler initialized");
    }

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        try (var ignored = CloseableThreadContext.put("service", "payment-service")
                .put("version", buildInfo.version())
                .put("commitSha", buildInfo.commitSha())) {
            logger.info("handleRequest: request received");
            return handleEvent(event);
        }
    }

    private APIGatewayV2HTTPResponse handleEvent(APIGatewayV2HTTPEvent event) {
        if (event == null || event.getRequestContext() == null || event.getRequestContext().getHttp() == null) {
            logger.warn("handleEvent: invalid API Gateway request");
            return response(400, error(null, "BadRequestException", null, "Invalid API Gateway request"));
        }

        String method = event.getRequestContext().getHttp().getMethod();
        String path = event.getRawPath();
        if ("GET".equalsIgnoreCase(method) && "/internal/version".equals(path)) {
            logger.info("handleEvent: returning running build information");
            return response(200, buildInfo);
        }
        if (!"POST".equalsIgnoreCase(method) || !"/payments".equals(path)) {
            logger.warn("handleEvent: route not found");
            return response(404, error(null, "NotFoundException", null, "Route not found"));
        }

        PaymentRequest request;
        try {
            logger.info("handleEvent: parsing payment request body");
            request = JsonSupport.mapper().readValue(decodeBody(event), PaymentRequest.class);
            if (request == null) {
                throw new IllegalArgumentException("Request body must be a JSON object");
            }
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            try (var ignored = CloseableThreadContext.put("exceptionType", "MalformedRequestException")) {
                logger.warn("handleEvent: Malformed JSON request body");
            }
            return response(400, error(
                    null,
                    "MalformedRequestException",
                    null,
                    "Malformed JSON request body"));
        }

        String transactionId = request.transactionId();
        String safeTransactionId = transactionId == null ? "" : transactionId.replaceAll("[\\p{Cntrl}]", "");
        if (safeTransactionId.length() > 128) {
            safeTransactionId = safeTransactionId.substring(0, 128);
        }
        try (var ignored = CloseableThreadContext.putAll(safeTransactionId.isBlank()
                ? Map.of() : Map.of("transactionId", safeTransactionId))) {
            ObjectNode requestLog = JsonSupport.mapper().createObjectNode();
            requestLog.put("transactionId", safeTransactionId.isBlank() ? null : safeTransactionId);
            requestLog.put("customerIdProvided", request.customerId() != null && !request.customerId().isBlank());
            requestLog.put("accountNumberProvided", request.accountNumber() != null && !request.accountNumber().isBlank());
            requestLog.put("amountProvided", request.amount() != null);
            requestLog.put("referenceProvided", request.reference() != null && !request.reference().isBlank());
            logger.info("handleEvent: payment request parsed; request={}", requestLog);
            try {
                logger.info("handleEvent: calling PaymentRequestValidator.validate");
                validator.validate(request);
                logger.info("handleEvent: calling PaymentService.process");
                PaymentResponse paymentResponse = paymentService.process(request);
                logger.info("handleEvent: payment request accepted; status={}", paymentResponse.status());
                return response(200, paymentResponse);
            } catch (ValidationException exception) {
                return response(400, error(
                        request.transactionId(),
                        exception.getClass().getSimpleName(),
                        exception.getField(),
                        exception.getMessage()));
            } catch (Exception exception) {
                try (var failure = CloseableThreadContext.put("exceptionType", exception.getClass().getSimpleName())) {
                    logger.error("handleEvent: unexpected payment processing failure");
                }
                return response(500, error(null, "InternalServerError", null, "An unexpected error occurred"));
            }
        }
    }

    private ApiError error(String transactionId, String exceptionType, String field, String message) {
        return new ApiError(transactionId, exceptionType, field, message, buildInfo.version(), buildInfo.commitSha());
    }

    private String decodeBody(APIGatewayV2HTTPEvent event) {
        logger.info("decodeBody: decoding payment request");
        if (event.getBody() == null) {
            throw new IllegalArgumentException("Request body is missing");
        }
        if (Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            return new String(Base64.getDecoder().decode(event.getBody()), StandardCharsets.UTF_8);
        }
        return event.getBody();
    }

    private APIGatewayV2HTTPResponse response(int statusCode, Object body) {
        logger.info("response: serializing HTTP response; statusCode={}", statusCode);
        try {
            String json = JsonSupport.mapper().writeValueAsString(body);
            ObjectNode responseLog = JsonSupport.mapper().createObjectNode();
            if (body instanceof PaymentResponse payment) {
                responseLog.put("transactionId", ThreadContext.get("transactionId"));
                responseLog.put("status", payment.status());
                responseLog.put("message", payment.message());
                responseLog.put("version", payment.version());
                responseLog.put("commitSha", payment.commitSha());
            } else if (body instanceof ApiError error) {
                responseLog.put("transactionId", ThreadContext.get("transactionId"));
                responseLog.put("exceptionType", error.exceptionType());
                responseLog.put("field", error.field());
                responseLog.put("message", error.message());
                responseLog.put("version", error.version());
                responseLog.put("commitSha", error.commitSha());
            } else if (body instanceof BuildInfo info) {
                responseLog.put("version", info.version());
                responseLog.put("commitSha", info.commitSha());
            }
            logger.info("response: HTTP response; statusCode={}; body={}", statusCode, responseLog);
            return response(statusCode, json);
        } catch (JsonProcessingException exception) {
            logger.error("response: JSON serialization failed; exceptionType={}", exception.getClass().getSimpleName());
            logger.info("response: HTTP response; statusCode=500; body={}", INTERNAL_ERROR_JSON);
            return response(500, INTERNAL_ERROR_JSON);
        }
    }

    private APIGatewayV2HTTPResponse response(int statusCode, String body) {
        logger.info("response: returning HTTP response; statusCode={}", statusCode);
        return APIGatewayV2HTTPResponse.builder()
                .withStatusCode(statusCode)
                .withHeaders(RESPONSE_HEADERS)
                .withBody(body)
                .withIsBase64Encoded(false)
                .build();
    }
}
