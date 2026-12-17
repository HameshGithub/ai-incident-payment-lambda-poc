package com.example.incidentdemo.payment.validation;

import com.example.incidentdemo.payment.exception.ValidationException;
import com.example.incidentdemo.payment.model.PaymentRequest;

import java.math.BigDecimal;

public class PaymentRequestValidator {
    public void validate(PaymentRequest request) {
        if (request.transactionId() == null || request.transactionId().isBlank()) {
            throw mandatory("transactionId");
        }
        if (request.customerId() == null || request.customerId().isBlank()) {
            throw mandatory("customerId");
        }
        if (request.amount() == null) {
            throw mandatory("amount");
        }
        if (request.amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new ValidationException("amount", "Validation error: amount must be positive");
        }
    }

    private ValidationException mandatory(String field) {
        return new ValidationException(field, "Validation error: " + field + " is mandatory");
    }
}
