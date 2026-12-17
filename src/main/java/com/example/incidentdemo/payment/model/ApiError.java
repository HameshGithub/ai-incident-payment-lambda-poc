package com.example.incidentdemo.payment.model;

public record ApiError(
        String transactionId,
        String exceptionType,
        String field,
        String message,
        String version,
        String commitSha) {
}
