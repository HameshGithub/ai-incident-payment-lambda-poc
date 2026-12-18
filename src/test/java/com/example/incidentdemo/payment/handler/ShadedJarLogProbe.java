package com.example.incidentdemo.payment.handler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.example.incidentdemo.payment.util.JsonSupport;
import org.apache.logging.log4j.ThreadContext;

public class ShadedJarLogProbe {
    public static void main(String[] args) throws Exception {
        APIGatewayV2HTTPEvent event = JsonSupport.mapper().readValue("""
                {
                  "version":"2.0",
                  "rawPath":"/payments",
                  "requestContext":{"http":{"method":"POST"}},
                  "body":"{\\"transactionId\\":\\"TX123\\",\\"customerId\\":\\"PRIVATE-CUSTOMER\\",\\"accountNumber\\":\\"PRIVATE-ACCOUNT\\",\\"amount\\":1}"
                }
                """, APIGatewayV2HTTPEvent.class);
        ThreadContext.put("AWSRequestId", "request-id-should-not-appear");
        try {
            PaymentApiHandler handler = new PaymentApiHandler();
            var response = handler.handleRequest(event, null);
            System.out.println("RESPONSE_STATUS=" + response.getStatusCode());
            System.out.println("SUCCESS_BODY=" + response.getBody());
            event.setBody("{\"transactionId\":\"TX123\",\"accountNumber\":\"PRIVATE-ACCOUNT\",\"amount\":1}");
            var invalid = handler.handleRequest(event, null);
            System.out.println("INVALID_STATUS=" + invalid.getStatusCode());
            System.out.println("INVALID_BODY=" + invalid.getBody());
        } finally {
            ThreadContext.remove("AWSRequestId");
        }
    }
}
