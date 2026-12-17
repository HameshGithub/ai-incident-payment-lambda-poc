# Payment API Lambda POC — v1.0.0

This README contains the complete project and operational guide for **v1.0.0**. The application is a standalone Java AWS Lambda for API Gateway HTTP API payload format 2.0. It does not use Spring Boot or an embedded HTTP server, and simulates acceptance only—it does not transfer money, access a database, or call third parties. In this release, `accountNumber` is optional.

This sample remains separate from `incident-analysis-lambda`. No analyser code, AWS resources, or infrastructure-as-code are included.

## Application and API

Handler: `com.example.incidentdemo.payment.handler.PaymentApiHandler`

`POST /payments` accepts JSON with:

| Field | Requirement in v1.0.0 |
|---|---|
| `transactionId` | Required, nonblank |
| `customerId` | Required, nonblank |
| `accountNumber` | Optional |
| `amount` | Required, positive decimal |
| `reference` | Optional |

A valid request returns HTTP 200 and a synthetic `ACCEPTED` response. Validation errors and malformed JSON return HTTP 400 with a JSON error containing `transactionId` when available, `exceptionType`, `field` when applicable, and `message`. Unexpected errors return HTTP 500 with a generic safe message. `GET /internal/version` returns the running version and commit SHA.

API Gateway responses use the proxy envelope (`statusCode`, `headers`, `body`, `isBase64Encoded`). The handler decodes Base64 bodies when the v2 event marks `isBase64Encoded` true.

All response bodies—including success, validation, malformed-request, not-found, and internal-error responses—are serialized as proper JSON with Jackson and returned with `Content-Type: application/json`. The handler does not return Java object string representations or unencoded error text.

## Build, test, and package

Use JDK 25 and Maven:

```bash
mvn test
mvn clean verify
```

`mvn clean verify` also starts the shaded JAR in a separate JVM and checks INFO lifecycle logging in text and JSON formats. This catches Log4j plugin-discovery problems that tests on the unshaded classpath can miss.

The deployable shaded JAR is `target/ai-incident-payment-lambda-poc-1.0.0.jar`. The Maven build targets Java 25 and fixes the archive timestamp for repeatable builds. AWS currently documents the managed Lambda Java 25 runtime (`java25`, Amazon Linux 2023): [AWS Lambda Java runtimes](https://docs.aws.amazon.com/lambda/latest/dg/lambda-java.html).

Build the artifact with the exact source revision:

```bash
git rev-parse HEAD
mvn clean verify -Dgit.commit.sha="$(git rev-parse HEAD)"
```

The JAR manifest contains `Implementation-Version` and `Git-Commit-SHA`. At deployment, set `PAYMENT_API_VERSION=v1.0.0` and `GIT_COMMIT_SHA` to the full source SHA. Environment variables override manifest values; absent values are reported as `unknown`. Record the artifact checksum alongside the release and deployment information.

## AWS Console setup

The steps below create a separate, protected POC endpoint. Do not reuse the `incident-analysis-lambda` role or leave an unauthenticated public endpoint unattended.

### Create the Lambda

1. In AWS Console, go to **Lambda → Create function → Author from scratch**.
2. Set function name to `payment-api-lambda` and runtime to **Java 25**.
3. Create a new execution role dedicated to this function. Grant CloudWatch Logs permissions, typically through `AWSLambdaBasicExecutionRole`. Do not add broad administrative or payment permissions.
4. Upload `target/ai-incident-payment-lambda-poc-1.0.0.jar` under **Code → Upload from → .zip or .jar file**.
5. Under **Runtime settings → Edit**, set the handler:

   ```text
   com.example.incidentdemo.payment.handler.PaymentApiHandler
   ```

6. Under **Configuration → Environment variables**, set `PAYMENT_API_VERSION` to `v1.0.0` and `GIT_COMMIT_SHA` to the full SHA used to build the artifact. Use only synthetic identifiers; never enter credentials or real customer/account data.

### Create a protected HTTP API

1. Open **API Gateway → Create API → HTTP API → Build**.
2. Add a Lambda integration to `payment-api-lambda` and use integration payload format **2.0**.
3. Add routes `POST /payments` and `GET /internal/version`, attaching the Lambda integration to both.
4. Set route authorization to **AWS_IAM**. Grant invoke rights only to intended caller identities, using least privilege and short-lived credentials.
5. Deploy to a stage such as `poc` and note the invoke URL.
6. Review the Lambda resource-based policy and restrict invocation to the intended API/stage/routes where supported.

### Call the API with Postman

Use the stage invoke URL as `{{baseUrl}}`. For each request, set `Content-Type: application/json`. For routes protected by `AWS_IAM`, select **Authorization → AWS Signature**, use the intended short-lived AWS credentials and region, and set service name to `execute-api`. Do not commit credentials or share secrets in collections.

#### Successful request with account number

`POST {{baseUrl}}/payments`

```json
{
  "transactionId": "TX124",
  "customerId": "DEMO-C001",
  "accountNumber": "DEMO-ACCOUNT-001",
  "amount": 100.00,
  "reference": "DEMO-ORDER-101"
}
```

Expected: HTTP 200 with `status: "ACCEPTED"`, transaction ID, version, and commit SHA. This is only a simulation.

#### Successful v1.0.0 request without account number

`POST {{baseUrl}}/payments`

```json
{
  "transactionId": "TX123",
  "customerId": "DEMO-C001",
  "amount": 100.00,
  "reference": "DEMO-ORDER-100"
}
```

Expected in v1.0.0: HTTP 200. This request is valid because `accountNumber` is optional.

#### Validation failure

```json
{
  "transactionId": "TX126",
  "customerId": " ",
  "amount": 10
}
```

Expected: HTTP 400 and a JSON response with `exceptionType: "ValidationException"`, `field: "customerId"`, and `message: "Validation error: customerId is mandatory"`.

Other HTTP 400 cases include missing or blank `transactionId`, missing `customerId`, missing or non-positive `amount`, and malformed JSON. Unexpected internal errors return HTTP 500 with a generic message, not exception details.

#### Version check

`GET {{baseUrl}}/internal/version`

Expected: HTTP 200 with a JSON object containing `version` and `commitSha`. Values come from Lambda environment variables when configured, otherwise the JAR manifest, or `unknown`.

## CloudWatch logs

Open **CloudWatch → Logs → Log groups → `/aws/lambda/payment-api-lambda`**, then open the newest log stream and search for a synthetic transaction ID such as `TX123`.

The handler, validator and service use SLF4J class loggers backed by AWS Lambda's Log4j2 appender configured in `src/main/resources/log4j2.xml`. Lambda request IDs are scoped to each invocation and cleared afterwards. `AWS_LAMBDA_LOG_FORMAT=JSON` selects the Lambda JSON format; otherwise the config defaults to text. `AWS_LAMBDA_LOG_LEVEL` controls the threshold and defaults to `INFO`.

Each class calls its own logger directly. Invocation logs carry `service`, `version`, `commitSha`, the Lambda request ID, and the transaction ID when available in Log4j's thread context. Validation failures also include `exceptionType` and `field`. In JSON mode the Lambda layout emits these context values as JSON fields; text mode prints the context alongside the message.

Request logs include a sanitized JSON summary with the transaction ID and whether fields were provided, not the raw body, account number, customer ID, amount, or reference. Response logs include the HTTP status and an allowlisted JSON body; the transaction ID is sanitized and truncated to 128 characters. Initialization and each request-processing stage log at INFO; validation failures at WARN; unexpected failures at ERROR without exception messages or stack traces. DTO/model classes intentionally do not log values.

Example request and response messages (shown without the surrounding Log4j layout):

```text
handleEvent: payment request parsed; request={"transactionId":"TX123","customerIdProvided":true,"accountNumberProvided":false,"amountProvided":true,"referenceProvided":true}
response: HTTP response; statusCode=200; body={"transactionId":"TX123","status":"ACCEPTED","message":"Payment request accepted for simulation","version":"v1.0.0","commitSha":"0123456789abcdef"}
```

Example JSON-mode validation event (IDs are illustrative):

```json
{"timestamp":"2026-01-01T00:00:00.000Z","level":"WARN","message":"validate: Validation error: customerId is mandatory","logger":"com.example.incidentdemo.payment.validation.PaymentRequestValidator","service":"payment-service","version":"v1.0.0","commitSha":"0123456789abcdef","transactionId":"TX123","exceptionType":"ValidationException","field":"customerId","AWSRequestId":"example-request-id"}
```

If CloudWatch shows only Lambda START/END/REPORT entries, upload the newly built shaded JAR, verify that the invoked version or alias points to it, and check that Lambda application log filtering and `AWS_LAMBDA_LOG_LEVEL` both permit INFO.

## v1.0.0 release test plan

Before creating the release:

1. Run `mvn clean verify` using JDK 25.
2. Confirm tests cover API Gateway HTTP API v2.0 event JSON and the proxy response envelope.
3. Confirm valid requests work both with and without `accountNumber`.
4. Confirm missing/blank `transactionId` or `customerId`, missing/non-positive `amount`, malformed JSON, and internal errors produce the documented responses.
5. Confirm logs contain transaction ID and exception details without customer/account values.
6. Build from the intended source SHA and inspect the shaded JAR manifest and Lambda environment values.
7. In a protected test stage, verify both routes, IAM authorization, the running version response, and CloudWatch logs.

Record the full SHA, JAR checksum, and version. Set Lambda `PAYMENT_API_VERSION=v1.0.0` and `GIT_COMMIT_SHA` to the exact source SHA. These values identify the running build but do not alone prove deployment.

After review, commit and tag this release as `v1.0.0` and create the GitHub Release manually. **Stop at v1.0.0**; do not make `accountNumber` mandatory or implement v1.1.0 before the user confirms that real release.

## Illustrative deployment manifest

The following is an example format only. It is not evidence that an AWS deployment exists.

```json
{
  "_notice": "Illustrative example only. This file is not evidence that any AWS deployment exists.",
  "functionName": "payment-api-lambda",
  "applicationVersion": "v1.0.0",
  "commitSha": "0123456789abcdef0123456789abcdef01234567",
  "runtime": "java25",
  "handler": "com.example.incidentdemo.payment.handler.PaymentApiHandler",
  "apiType": "HTTP API",
  "payloadFormatVersion": "2.0",
  "routes": [
    "POST /payments",
    "GET /internal/version"
  ],
  "authorization": "AWS_IAM",
  "deployed": false
}
```

## Source map for future incident analysis

- Validator: `src/main/java/com/example/incidentdemo/payment/validation/PaymentRequestValidator.java`, method `validate`.
- Release version: Maven project version and JAR manifest `Implementation-Version`, overridable by `PAYMENT_API_VERSION`.
- Commit SHA: JAR manifest `Git-Commit-SHA`, overridable by `GIT_COMMIT_SHA`.

These are source/build/deployment identification points only. This project does not connect to GitHub, Bedrock, or `incident-analysis-lambda`. A GitHub release alone is not proof of deployed code; compare the deployed Lambda's configured/build metadata and running version endpoint against the artifact and source SHA.
