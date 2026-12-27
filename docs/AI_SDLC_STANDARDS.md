# AI in the software delivery lifecycle

This document sets how a regulated capital-markets engineering team uses GitHub Copilot, Claude Code and OpenAI Codex while building and operating services such as this one. It applies to application code, tests, infrastructure, prompts, documentation and pull-request review.

The tools accelerate drafting. They do not own a change, approve a change, or decide that a control has been met. A named engineer remains accountable for every line that reaches `main`.

## Principles

1. Human accountability. The author of a pull request is responsible for correctness, security and regulatory fitness, including content suggested by a tool.
2. Least disclosure. Client data, personal data, credentials, unpublished positions, and production prompts are not pasted into an assistant unless that assistant is an approved enterprise deployment with contractual data controls.
3. Evidence over fluency. A suggestion is accepted only after the author can explain it and the automated gates have passed.
4. Traceability. Material use of an assistant is recorded in the pull request so that review and later audit can see where generated content entered the change.
5. Fail closed. If a tool, a gate or a reviewer cannot establish that a change is safe, the change does not merge.

## Approved use

Assistants may be used to:

- draft or refactor code against an existing design, provided the author reviews the result line by line;
- propose unit and integration tests, including edge cases the author then confirms;
- explain unfamiliar code, stack traces and library behaviour;
- draft documentation, runbooks and pull-request descriptions;
- suggest review comments, which a human reviewer still decides whether to raise.

Assistants must not be used to:

- invent risk figures, limit decisions, client instructions or regulatory interpretations and present them as fact;
- generate or modify authentication, authorisation, cryptography, redaction or audit logic without a security-aware reviewer who did not author the change;
- disable, weaken or bypass a CI gate, a coverage threshold, a suppression rule or a branch protection rule;
- produce exploit code, credential material, or instructions for unauthorised access;
- commit secrets, even temporary ones, or echo secrets from logs and configuration.

## Data handling

| Input | Copilot, Claude Code, Codex |
| --- | --- |
| Public documentation and this repository's source | Allowed |
| Synthetic fixtures and mocked market data | Allowed |
| Internal design notes without client identifiers | Allowed on an enterprise deployment |
| Client names, account numbers, personal data, credentials | Not allowed |
| Production prompts, model outputs or audit records | Not allowed |
| MNPI or unpublished trading positions | Not allowed |

If a prompt would need prohibited data to be useful, stop and use a sanitised fixture instead. The redaction rules in this service are a runtime control; they are not a licence to send raw production text to a coding assistant.

## Coding

- Start from the existing architecture. Domain code stays free of Spring, AWS and servlet types. New model providers sit behind `BedrockGateway`.
- Prefer a failing test that states the required behaviour before accepting generated implementation.
- Generated code must compile with the repository's compiler flags, pass Spotless and SpotBugs, and keep the JaCoCo thresholds.
- Do not accept a large generated diff that the author has not read. Split it until each part can be reviewed.
- Prompts sent to a foundation model are source code. A change to `PromptFactory` or a workflow task text requires a prompt-version bump and a reviewer who understands the workflow contract.
- Deterministic figures, including limit utilisation, severity and escalation, stay in rule-based code. A model may narrate those figures and must not recompute them.

## Test generation

- Generated tests must assert behaviour, not merely that a method was called.
- A generated test that only restates the implementation is rejected.
- Security and resilience behaviour needs explicit tests: authentication, authorisation, redaction, prompt-injection handling, invalid model output, retry, circuit breaking and fallback.
- Fixtures use synthetic identifiers. Checksums in fixtures, such as ISIN and IBAN examples, must be valid or intentionally invalid, and the test must say which.
- Coverage numbers are a floor, not a goal. A change that lowers coverage below the configured thresholds does not merge.

## Pull-request review

Every pull request states:

- what changed and why;
- whether an assistant drafted any part of the change, and which parts the author rewrote;
- the verification that was run, with the command and the result;
- any residual risk, including prompt, model or fallback behaviour.

Reviewers check generated content with the same scrutiny as handwritten content, and with extra attention to:

- authentication and authorisation paths;
- error messages that might echo request content or secrets;
- logging of prompts, model output or personal data;
- retry logic that can amplify load on a dependency;
- tests that pass because they assert too little.

A reviewer who used an assistant to prepare comments remains responsible for those comments. Assistant output is not itself a review approval.

## Security gates

A change merges only when all of the following are true:

1. `./mvnw -B verify` passes, including Spotless, SpotBugs with FindSecBugs, and the JaCoCo thresholds.
2. The dependency vulnerability check reports no unsuppressed finding at CVSS 7 or above, or each suppression is justified in the repository.
3. The container image builds and the service answers a health check and one authenticated workflow call.
4. No secret is present in the diff, the image or the workflow logs.
5. Changes to security, redaction, audit or prompt handling have been reviewed by someone other than the author.

Branch protection should require the CI jobs on `main`. A failing or skipped required check blocks merge. Suppressing a finding requires a written reason in the same pull request.

## Model and prompt changes

- Record the prompt version in the audit event. Bump `PromptFactory.PROMPT_VERSION` whenever the system prompt, a task or an output schema changes.
- Evaluate a prompt change against the existing fixtures and at least one adversarial input: personal data, a credential, and a prompt-injection attempt.
- A new model identifier is a configuration change with a recorded evaluation, not a silent default change.
- Fallback behaviour is part of the product. A change that alters what callers receive when the model is unavailable needs the same review as a change to the happy path.

## Incident and exception handling

If generated code is found to have introduced a defect or a control failure, treat it as any other defect: contain, fix, add a regression test, and record what the assistant contributed. Repeated failures of the same kind are a reason to narrow the approved use of the tool, not a reason to lower the gate.

Exceptions to this standard are time-bounded, written, and approved by the engineering lead and the control owner for the affected system. An exception does not authorise disclosure of prohibited data.
