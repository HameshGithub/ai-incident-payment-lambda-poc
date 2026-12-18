package com.example.incidentdemo.payment.validation;

import com.example.incidentdemo.payment.exception.ValidationException;
import com.example.incidentdemo.payment.model.PaymentRequest;
import com.example.incidentdemo.payment.config.BuildInfo;
import org.apache.logging.log4j.CloseableThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Objects;

public class PaymentRequestValidator {
    private static final Logger logger = LoggerFactory.getLogger(PaymentRequestValidator.class);
    public PaymentRequestValidator() {
        this(BuildInfo.current());
    }

    public PaymentRequestValidator(BuildInfo buildInfo) {
        Objects.requireNonNull(buildInfo, "buildInfo");
        logger.info("PaymentRequestValidator initialized");
    }

    public void validate(PaymentRequest request) {
        logger.info("validate: validating payment request");
        try {
            if (request.transactionId() == null || request.transactionId().isBlank()) {
                throw mandatory("transactionId");
            }
            if (request.customerId() == null || request.customerId().isBlank()) {
                throw mandatory("customerId");
            }
            if (request.accountNumber() == null || request.accountNumber().isBlank()) {
                throw mandatory("accountNumber");
            }
            if (request.amount() == null) {
                throw mandatory("amount");
            }
            if (request.amount().compareTo(BigDecimal.ZERO) <= 0) {
                throw new ValidationException("amount", "Validation error: amount must be positive");
            }
            logger.info("validate: payment request validation passed");
        } catch (ValidationException exception) {
            try (var ignored = CloseableThreadContext.put("exceptionType", exception.getClass().getSimpleName())
                    .put("field", exception.getField())) {
                logger.warn("validate: {}", exception.getMessage());
            }
            throw exception;
        }
    }

    private ValidationException mandatory(String field) {
        return new ValidationException(field, "Validation error: " + field + " is mandatory");
    }
}
