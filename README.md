# CMG Bedrock Service

Reference service for capital-markets decision support. It exposes three authenticated REST workflows, calls a foundation model through Amazon Bedrock, and returns structured JSON with provenance, guardrail results and RFC 7807 errors.

The workflows are:

- desk commentary summarisation
- risk limit breach explanation
- market event triage

Limit utilisation, excess, severity and escalation are computed by fixed rules. The model supplies narrative only. Every response states whether a model or the deterministic fallback produced it.

This repository is a portfolio and skills-preparation build. It is not a production trading or risk system, and its output is decision support that a person must review.

## Architecture

```mermaid
flowchart LR
  Client[API client] --> Security[API key filter]
  Security --> Api[Workflow REST API]
  Api --> Engine[AI workflow engine]
  Engine --> Sanitise[Redaction and injection checks]
  Engine --> Gateway[Bedrock gateway]
  Gateway --> Mock[Mock gateway]
  Gateway --> Live[Bedrock Converse API]
  Engine --> Validate[Output validation and grounding]
  Engine --> Fallback[Rule-based fallback]
  Engine --> Audit[Metrics and audit log]
```

The code follows a hexagonal layout:

- `domain` holds workflow commands, results and the rule-based limit assessment.
- `application` runs the shared pipeline: sanitise, prompt, call the model, validate, ground, fall back, record metrics and audit.
- `adapter.in` is the REST API, security and problem-details handling.
- `adapter.out.bedrock` contains the mock gateway, the live Converse client, and the retry and circuit-breaker decorator.

`BEDROCK_MODE=mock` is the default. Mock mode needs no AWS account. Live mode uses the AWS SDK for Java v2 and the default credentials chain.

## Requirements

- Java 21
- The Maven wrapper in this repository
- Docker, for the container image and Compose

## Quickstart: mock mode

```bash
export CMG_API_KEY=local-analyst-key-0123456789
export CMG_OPS_API_KEY=local-ops-key-0123456789abc
./mvnw -B spring-boot:run
```

The service listens on port 8080. Mock mode is the default, so `BEDROCK_MODE` can be left unset.

```bash
curl -s http://localhost:8080/actuator/health

curl -s -X POST http://localhost:8080/api/v1/commentary/summaries \
  -H "Authorization: Bearer $CMG_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "desk": "RATES-LDN",
    "businessDate": "2026-12-22",
    "maxKeyPoints": 2,
    "entries": [
      {
        "recordedAt": "2026-12-22T09:15:00Z",
        "text": "10y UST sold off 6bp after payrolls. VaR utilisation rose to 92% of limit."
      },
      {
        "recordedAt": "2026-12-22T11:40:00Z",
        "text": "Two-way client flow in US0378331005. Liquidity thin in off-the-runs."
      }
    ]
  }'

curl -s -X POST http://localhost:8080/api/v1/risk/limit-breaches/explanations \
  -H "Authorization: Bearer $CMG_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "limitId": "LMT-RATES-VAR-001",
    "limitType": "VAR",
    "desk": "RATES-LDN",
    "currency": "USD",
    "limitValue": 5000000,
    "observedValue": 5900000,
    "observedAt": "2026-12-22T16:30:00Z",
    "contributors": [
      {"instrument": "UST 10Y", "exposure": 2400000, "dayOverDayChangePct": 18.5},
      {"instrument": "UST 30Y", "exposure": 1900000}
    ],
    "context": "Desk added duration ahead of the auction."
  }'

curl -s -X POST http://localhost:8080/api/v1/market-events/triage \
  -H "X-API-Key: $CMG_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "headline": "Rating agency downgrades Acme Corp to Ba1, outlook negative",
    "body": "The agency cited weaker cash flow. ACME 5.25 2031 bonds widened 40bp.",
    "source": "NEWSWIRE",
    "publishedAt": "2026-12-22T14:05:00Z",
    "watchlist": ["ACME 5.25 2031", "EURUSD"]
  }'
```

A successful response contains `result` and `meta`. `meta.source` is `MODEL` or `FALLBACK`. `meta.guardrails` reports redactions and other interventions. The `X-Correlation-Id` response header matches `meta.correlationId` and the structured logs.

The OpenAPI document is served at `http://localhost:8080/v3/api-docs`. Swagger UI is not bundled: the published `swagger-ui` webjar still includes DOMPurify 3.4.17, which is affected by CVE-2026-144292.

## Live Bedrock mode

Live mode calls the Amazon Bedrock Converse API. The process needs credentials from the default AWS chain, permission to invoke the configured model, and a region where that model is available.

```bash
export BEDROCK_MODE=live
export AWS_REGION=us-east-1
export BEDROCK_MODEL_ID=amazon.nova-lite-v1:0
export CMG_API_KEY=local-analyst-key-0123456789
./mvnw -B spring-boot:run
```

Optional settings:

| Variable | Purpose |
| --- | --- |
| `BEDROCK_TIMEOUT` | Upper bound for one model call. Default `10s`. |
| `BEDROCK_MAX_ATTEMPTS` | Total attempts, including the first. Default `3`. |
| `BEDROCK_GUARDRAIL_ID` | Amazon Bedrock Guardrail applied to each Converse call. |
| `BEDROCK_ENDPOINT_OVERRIDE` | Alternate endpoint, for example a VPC interface endpoint. |
| `AI_FALLBACK_ENABLED` | When `false`, a failed model path returns HTTP 503 instead of a fallback. |

The SDK's own retries are disabled. One retry budget and one circuit breaker wrap both mock and live mode, so a request cannot multiply retries across layers. Before a live or mock call, free text is scanned for personal data and secrets and those values are replaced with placeholders.

## Resilience rehearsal

Mock mode can inject latency and failures without AWS:

```bash
export BEDROCK_MOCK_FAILURE_RATE=1.0
export BEDROCK_MOCK_FAILURE_TYPE=THROTTLING
```

`BEDROCK_MOCK_FAILURE_TYPE` accepts `THROTTLING`, `TIMEOUT`, `UNAVAILABLE` and `MALFORMED_OUTPUT`. With fallback enabled, the API still returns HTTP 200 and sets `meta.source` to `FALLBACK`.

## Container

```bash
cp .env.example .env
# edit the keys in .env
docker compose up --build
```

The image runs as an unprivileged user. Compose requires `CMG_API_KEY`. Live mode additionally needs AWS credentials supplied at runtime, not baked into the image.

## Security

- `/api/**` requires an API key with the `ANALYST` role, sent as `Authorization: Bearer` or `X-API-Key`.
- `/actuator/health` and the liveness and readiness probes are open and return no component detail to anonymous callers.
- Other exposed actuator endpoints require the `OPS` role.
- The service refuses to start unless at least one analyst key of 16 or more characters is configured.
- Request bodies are bound strictly: unknown properties, scalar coercion and trailing JSON are rejected.
- Errors are `application/problem+json` documents with a stable `urn:cmg:problem:*` type and the correlation ID.

## Observability

Logs are structured JSON in ECS format. Each request carries a correlation ID, and each workflow execution writes an audit event on the `cmg.audit` logger with the prompt version, a SHA-256 of the prompt, token usage or fallback reason, and guardrail counts. The prompt itself is not logged.

Custom meters include:

- `cmg.ai.workflow.duration`
- `cmg.ai.fallbacks`
- `cmg.bedrock.call.duration`
- `cmg.bedrock.errors`
- `cmg.bedrock.retries`
- `cmg.bedrock.tokens`
- `cmg.guardrail.redactions`
- `cmg.guardrail.flags`

Scrape them from `/actuator/prometheus` with the ops key.

## Tests and quality gates

```bash
./mvnw -B verify
```

This runs the JUnit 5 suite, Spotless, SpotBugs with FindSecBugs, and the JaCoCo line and branch thresholds. CI repeats that build, scans dependencies for known vulnerabilities, and builds the container image.

The build stays on Spring Boot 3.5.16 and overrides Tomcat, Log4j, HttpClient 5 and HttpCore 5 to releases that contain published fixes. Spring Framework 6.2.19 and Spring Security 6.5.11 are the latest OSS releases on Maven Central, so the remaining Spring CVEs are recorded in `config/dependency-check-suppressions.xml` with an expiry of 2027-03-31. The service does not use the features those advisories describe.

## Walkthrough

1. Start the service in mock mode and call the health endpoint.
2. Call each workflow with the analyst key and confirm `meta.source` is `MODEL`.
3. Repeat a commentary call that contains an email address and confirm the address is absent from the result and counted in `meta.guardrails.redactions`.
4. Call a workflow without a key and confirm HTTP 401 with a problem document.
5. Set `BEDROCK_MOCK_FAILURE_RATE=1.0` and confirm the response is a fallback with a stated reason.
6. Read `/actuator/prometheus` with the ops key and confirm the workflow and Bedrock meters moved.

## Engineering standards

How this team governs Copilot, Claude Code and Codex is defined in:

- `docs/AI_SDLC_STANDARDS.md`
- `AGENTS.md`
- `.github/copilot-instructions.md`
- `.github/pull_request_template.md`

## Licence

Apache License 2.0. See `LICENSE`.
