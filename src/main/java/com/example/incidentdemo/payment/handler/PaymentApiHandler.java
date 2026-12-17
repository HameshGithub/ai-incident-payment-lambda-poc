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
import com.example.incidentdemo.payment.util.StructuredLogger;
import com.example.incidentdemo.payment.validation.PaymentRequestValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;

public class PaymentApiHandler implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {
    private static final Map<String, String> RESPONSE_HEADERS = Map.of("content-type", "application/json");
    private static final String INTERNAL_ERROR_BODY =
            "{\"transactionId\":null,\"exceptionType\":\"InternalServerError\",\"field\":null,\"message\":\"An unexpected error occurred\"}";

    private final PaymentRequestValidator validator;
    private final PaymentService paymentService;
    private final BuildInfo buildInfo;
    private final StructuredLogger structuredLogger;

    public PaymentApiHandler() {
        this(BuildInfo.current(), new PaymentRequestValidator());
    }

    public PaymentApiHandler(BuildInfo buildInfo, PaymentRequestValidator validator) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.paymentService = new PaymentService(buildInfo);
        this.structuredLogger = new StructuredLogger(buildInfo);
    }

    public PaymentApiHandler(
            BuildInfo buildInfo,
            PaymentRequestValidator validator,
            PaymentService paymentService) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
        this.validator = Objects.requireNonNull(validator, "validator");
        this.paymentService = Objects.requireNonNull(paymentService, "paymentService");
        this.structuredLogger = new StructuredLogger(buildInfo);
    }

    @Override
    public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
        if (event == null || event.getRequestContext() == null || event.getRequestContext().getHttp() == null) {
            return response(400, new ApiError(null, "BadRequestException", null, "Invalid API Gateway request"));
        }

        String method = event.getRequestContext().getHttp().getMethod();
        String path = event.getRawPath();
        if ("GET".equalsIgnoreCase(method) && "/internal/version".equals(path)) {
            return response(200, buildInfo);
        }
        if (!"POST".equalsIgnoreCase(method) || !"/payments".equals(path)) {
            return response(404, new ApiError(null, "NotFoundException", null, "Route not found"));
        }

        PaymentRequest request;
        try {
            request = JsonSupport.mapper().readValue(decodeBody(event), PaymentRequest.class);
            if (request == null) {
                throw new IllegalArgumentException("Request body must be a JSON object");
            }
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            structuredLogger.requestFailed(
                    null,
                    "MalformedRequestException",
                    null,
                    "Malformed JSON request body");
            return response(400, new ApiError(
                    null,
                    "MalformedRequestException",
                    null,
                    "Malformed JSON request body"));
        }

        try {
            validator.validate(request);
            PaymentResponse paymentResponse = paymentService.process(request);
            structuredLogger.requestAccepted(request.transactionId());
            return response(200, paymentResponse);
        } catch (ValidationException exception) {
            structuredLogger.requestFailed(
                    request.transactionId(),
                    exception.getClass().getSimpleName(),
                    exception.getField(),
                    exception.getMessage());
            return response(400, new ApiError(
                    request.transactionId(),
                    exception.getClass().getSimpleName(),
                    exception.getField(),
                    exception.getMessage()));
        } catch (Exception exception) {
            structuredLogger.internalError(request.transactionId(), exception.getClass().getSimpleName());
            return response(500, INTERNAL_ERROR_BODY);
        }
    }

    private String decodeBody(APIGatewayV2HTTPEvent event) {
        if (event.getBody() == null) {
            throw new IllegalArgumentException("Request body is missing");
        }
        if (Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            return new String(Base64.getDecoder().decode(event.getBody()), StandardCharsets.UTF_8);
        }
        return event.getBody();
    }

    private APIGatewayV2HTTPResponse response(int statusCode, Object body) {
        try {
            return response(statusCode, JsonSupport.mapper().writeValueAsString(body));
        } catch (JsonProcessingException exception) {
            structuredLogger.internalError(null, exception.getClass().getSimpleName());
            return response(500, INTERNAL_ERROR_BODY);
        }
    }

    private APIGatewayV2HTTPResponse response(int statusCode, String body) {
        return APIGatewayV2HTTPResponse.builder()
                .withStatusCode(statusCode)
                .withHeaders(RESPONSE_HEADERS)
                .withBody(body)
                .withIsBase64Encoded(false)
                .build();
    }
}
