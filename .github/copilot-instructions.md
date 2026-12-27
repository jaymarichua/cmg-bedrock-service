# GitHub Copilot instructions

Follow `AGENTS.md` and `docs/AI_SDLC_STANDARDS.md`.

When suggesting code for this repository:

- Keep the hexagonal boundaries. Do not import Spring, AWS SDK or servlet types into `com.cmg.bedrock.domain`.
- Use records for commands, results and configuration. Keep collections immutable.
- Validate request bodies with Bean Validation and return problem details for every error.
- Never log or return API keys, prompts, raw model output or unredacted personal data.
- Compute limit utilisation and severity in `LimitAssessment`, not in a prompt or a model response.
- Treat model output as untrusted. Parse it with the strict mapper and reject unknown fields, unknown enum values and constraint violations.
- Prefer deterministic tests. Mock mode is the default; do not require AWS credentials in tests.
- Do not suggest disabling Spotless, SpotBugs, JaCoCo, authentication or the dependency check.

When suggesting tests, assert the observable result: status, problem type, response fields, metric names and fallback reason. Include the failure path when the change affects security, redaction or resilience.
