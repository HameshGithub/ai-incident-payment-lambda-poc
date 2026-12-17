package com.example.incidentdemo.payment.model;

public record PaymentResponse(
        String transactionId,
        String status,
        String message,
        String version,
        String commitSha) {
}
