package com.example.incidentdemo.payment.service;

import com.example.incidentdemo.payment.config.BuildInfo;
import com.example.incidentdemo.payment.model.PaymentRequest;
import com.example.incidentdemo.payment.model.PaymentResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

public class PaymentService {
    private static final Logger logger = LoggerFactory.getLogger(PaymentService.class);
    private final BuildInfo buildInfo;

    public PaymentService(BuildInfo buildInfo) {
        this.buildInfo = Objects.requireNonNull(buildInfo, "buildInfo");
        logger.info("PaymentService initialized");
    }

    public PaymentResponse process(PaymentRequest request) {
        logger.info("process: processing simulated payment");
        PaymentResponse response = new PaymentResponse(
                request.transactionId(),
                "ACCEPTED",
                "Payment request accepted for simulation",
                buildInfo.version(),
                buildInfo.commitSha());
        logger.info("process: simulated payment completed; status={}", response.status());
        return response;
    }
}
