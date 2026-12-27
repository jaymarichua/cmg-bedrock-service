# Agent instructions

These instructions apply to Claude Code, OpenAI Codex, GitHub Copilot and any other coding agent working in this repository. The fuller control standard is `docs/AI_SDLC_STANDARDS.md`.

## What this repository is

A Spring Boot 3 service that exposes three capital-markets decision-support workflows: desk commentary summarisation, risk limit breach explanation, and market event triage. Amazon Bedrock is reached through the `BedrockGateway` port. Mock mode is the default and needs no AWS credentials.

## Commands

```bash
./mvnw -B verify
./mvnw -B spotless:apply
docker compose up --build
```

`verify` runs the tests, Spotless, SpotBugs with FindSecBugs, and the JaCoCo thresholds. Do not skip those gates to make a change pass.

## Architecture rules

- `domain` has no dependency on Spring, AWS, servlets or the application layer.
- `application` depends on domain and on ports. It does not depend on adapters.
- Inbound adapters do not call outbound adapters directly.
- Limit utilisation, excess, severity and escalation are computed by `LimitAssessment`. A model must not decide them.
- Free text is sanitised before it is placed in a prompt. Model output is parsed strictly and grounded in the request before it is returned.
- Every error response is an RFC 7807 problem document with a correlation ID.

## Working rules

- Do not commit secrets. API keys and AWS credentials come from the environment.
- Do not log prompts, model output, API keys or personal data.
- Do not weaken authentication, redaction, validation, retry bounds or CI gates.
- Add or update tests for the behaviour you change, including failure paths.
- Keep pull requests reviewable. Say which parts an assistant drafted.
- Do not paste client data, credentials or production prompts into an assistant.

## Done means

The change builds with `./mvnw -B verify`, the relevant tests cover the new behaviour, and the pull request describes the verification that was run.
