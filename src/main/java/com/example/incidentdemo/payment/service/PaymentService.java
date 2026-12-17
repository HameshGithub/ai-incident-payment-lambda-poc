package com.example.incidentdemo.payment.service;

import com.example.incidentdemo.payment.config.BuildInfo;
import com.example.incidentdemo.payment.model.PaymentRequest;
import com.example.incidentdemo.payment.model.PaymentResponse;

import java.util.Objects;

public class PaymentService {
    private final BuildInfo buildInfo;

    public PaymentService(BuildInfo buildInfo) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
    }

    public PaymentResponse process(PaymentRequest request) {
        return new PaymentResponse(
                request.transactionId(),
                "ACCEPTED",
                "Payment request accepted for simulation",
                buildInfo.version(),
                buildInfo.commitSha());
    }
}
