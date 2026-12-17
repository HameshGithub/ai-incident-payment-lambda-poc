package com.example.incidentdemo.payment.model;

import java.math.BigDecimal;

public record PaymentRequest(
        String transactionId,
        String customerId,
        String accountNumber,
        BigDecimal amount,
        String reference) {
}
