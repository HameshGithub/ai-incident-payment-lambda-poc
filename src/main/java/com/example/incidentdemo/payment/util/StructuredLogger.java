package com.example.incidentdemo.payment.util;

import com.example.incidentdemo.payment.config.BuildInfo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class StructuredLogger {
    private static final Logger LOGGER = LoggerFactory.getLogger(StructuredLogger.class);
    private static final int MAX_TRANSACTION_ID_LENGTH = 128;
    private final BuildInfo buildInfo;

    public StructuredLogger(BuildInfo buildInfo) {
        this.buildInfo = buildInfo;
    }

    public void requestAccepted(String transactionId) {
        ObjectNode event = baseEvent("payment_accepted");
        addTransactionId(event, transactionId);
        write(event);
    }

    public void requestFailed(String transactionId, String exceptionType, String field, String message) {
        ObjectNode event = baseEvent("payment_rejected");
        addTransactionId(event, transactionId);
        event.put("exceptionType", exceptionType);
        if (field != null) {
            event.put("field", field);
        }
        event.put("message", message);
        write(event);
    }

    public void internalError(String transactionId, String exceptionType) {
        ObjectNode event = baseEvent("internal_error");
        addTransactionId(event, transactionId);
        event.put("exceptionType", exceptionType);
        write(event);
    }

    private ObjectNode baseEvent(String eventName) {
        ObjectNode event = JsonSupport.mapper().createObjectNode();
        event.put("service", "payment-service");
        event.put("event", eventName);
        event.put("version", buildInfo.version());
        event.put("commitSha", buildInfo.commitSha());
        return event;
    }

    private void addTransactionId(ObjectNode event, String transactionId) {
        if (transactionId != null && !transactionId.isBlank()) {
            event.put("transactionId", transactionId.substring(0, Math.min(transactionId.length(), MAX_TRANSACTION_ID_LENGTH)));
        }
    }

    private void write(ObjectNode event) {
        try {
            LOGGER.info(JsonSupport.mapper().writeValueAsString(event));
        } catch (JsonProcessingException exception) {
            LOGGER.error("{\"service\":\"payment-service\",\"event\":\"logging_error\"}");
        }
    }
}
