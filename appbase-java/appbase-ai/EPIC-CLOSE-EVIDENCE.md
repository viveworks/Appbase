# P01-E3069 Governed-AI Starter close evidence

This ledger is the durable N05 evidence index for epic `#3069`. It records anchors rather than
replacing exact-head hosted CI, independent review, task lifecycle, or owner close authority.

## Acceptance trace

| Epic acceptance criterion | Implementation and proof |
|---|---|
| Reactive provider-neutral completion and streaming | Merged PR `viveworks/Appbase#52`, head `888e2702ad97172781e881a561b59b6bd9006e37`, merge `06fe8a2629a2786be88232e52b352cd1f456f056`; contract and validation tests under `appbase-ai-core-common`. |
| OpenAI and Anthropic leaves share contracts and contain no governance duplication | Merged PR `viveworks/Appbase#61`, head `9021f6536b331f978f9cfa76728225e526cb3772`, merge `92368af2176ca345d56fc510336a23fb400f4ebf`; provider contract/HTTP-stub suites and `scripts/ci/ai-provider-mapping-mutation-test.sh`. |
| Pre-I/O budget authorization and terminal actual reconciliation | Merged PR `viveworks/Appbase#61`; `BudgetingChatModelTest`, `InMemoryBudgetLedgerTest`, and the N05 composed-chain tests. |
| Request/response/error/trace/log redaction with mutation proof | Merged PR `viveworks/Appbase#61`; `DefaultChatRedactorTest`, `GovernedChatModelTest`, `AppbaseChatTelemetryTest`, and `scripts/ci/ai-governance-mutation-test.sh`. |
| Bootstrap metrics/tracing without provider secrets | `AppbaseChatTelemetryTest#test_AC3294_1_metrics_spans_and_logs_contain_only_allowlisted_observation_data` captures metrics, spans, logs, MDC, baggage, and seeded sensitive values. |
| Full applicable build and external-test disposition | The N05 PR must cite exact-head public and governed hosted runs. Stacktest/emulator/live-provider calls are `NOT_SUPPORTED` for this library-only, injected-transport slice: no runtime stack, emulator, or billed credential is introduced. This is a disposition, not a green result. |
| Six-lens security/quality review | The N05 PR must carry the terminal record below and an independent exact-head review verdict. No unchecked or `NOT_MEASURED` row may be represented as passed. |
| Blocking dual-API amendment (AC8) | Merged PR `viveworks/Appbase#68`, head `d1dbfa0b42a5ded58274cf226a5db2d9adae39b3`, merge `39b64b2da215c11ad55e0c6e2ad07eff9b500eff`; shared conformance and module-boundary tests. |

## N05 composed-chain matrix

`GovernedAiFullChainTest` composes the real outer `GovernedChatModel`, inner
`BudgetingChatModel`, reference ledger, redactor, telemetry sink, and provider-neutral leaf for both
completion and streaming.

| Outcome | Completion assertion | Streaming assertion | Budget assertion |
|---|---|---|---|
| Success | provider receives redacted request; caller receives redacted response | split stream is redacted through terminal usage | actual usage replaces estimate |
| Missing policy/credentials | budget refusal makes zero provider calls; authentication is safely mapped | same two boundaries | refusal consumes zero; definitely-free authentication releases |
| Provider failure | safe neutral unavailable error | safe neutral unavailable error | ambiguous estimate retained |
| Cancellation | cancellation telemetry emitted | partial content redacted before cancellation telemetry | estimate retained without terminal usage |
| Ambiguous outcome | empty completion becomes invalid-response | terminal chunk without usage completes safely | estimate retained |

## N03 mutation ledger

The hosted harness requires every selector to match exactly once, restores the original source after
each mutant, and fails if any mutant survives.

| Mutant | Source boundary | Killing suite |
|---|---|---|
| `request-redaction-bypass` | `GovernedChatModel.safeRequest` | `GovernedAiFullChainTest` |
| `response-redaction-bypass` | `GovernedChatModel.safeResponse` | `GovernedAiFullChainTest` |
| `stream-redaction-bypass` | governed stream chunk redactor | `GovernedAiFullChainTest` |
| `failure-redaction-bypass` | governed failure mapping | `GovernedChatModelTest` |
| `telemetry-allowlist-bypass` | `AppbaseChatTelemetry.allow` | `AppbaseChatTelemetryTest` |
| `telemetry-mdc-bypass` | constant log emission with cleared MDC | `AppbaseChatTelemetryTest` |

The separate provider mapping harness kills OpenAI/Anthropic chunk-content, token-usage, and
authentication-error mutants (six additional mutants).

## Quality ledger

| Risk | Control | Regression evidence | Disposition |
|---|---|---|---|
| Raw request reaches a provider | outer fail-closed request redaction | request-bypass mutant plus composed success/policy cases | MEASURED in hosted mutation gate |
| Raw response/chunk/error reaches downstream | terminal and streaming redactors; fresh safe error | three boundary mutants plus split-secret tests | MEASURED in hosted mutation gate |
| Budget bypass/double reconciliation | pre-I/O reserve, call registry, versioned exactly-once ledger | budget concurrency, cancellation, failure, and composed-chain tests | MEASURED in unit/hosted CI |
| Secret or high-cardinality telemetry | closed event, finite allowlists, constant MDC-free logging | telemetry sink capture plus two telemetry mutants | MEASURED in hosted mutation gate |
| Provider wire drift | injected stub transports and neutral mapping | shared contracts, HTTP stub suites, six provider mutants | MEASURED without billed calls |
| Real provider availability/latency/cost | no credentials or billed calls in CI | no external endpoint in scope | NOT_MEASURED; operational validation belongs to credential-owning deployment |
| Distributed ledger durability | pluggable atomic `BudgetLedger` contract | in-memory reference contract only | NOT_MEASURED; durable implementation is intentionally outside this starter epic |

## Terminal six-lens record

This section is completed against the exact N05 head. Until a verdict and exact-head run links replace
the pending entries, it is evidence structure only and must not be described as a passed gate.

| Lens | Terminal evidence required | Current record |
|---|---|---|
| 1. Red-team / exploit-first | actor → action → impact attacks against the whole built AI surface; mandatory diff security floor | PENDING exact-head independent review |
| 2. Secure-code review | OWASP/CWE-grounded secret, injection, bounds, race, dependency, and error-surface audit | PENDING exact-head independent review |
| 3. Business logic and flow | reserve/reconcile state transitions attacked for replay, concurrency, cancellation, partial completion, and stale identity | Local evidence: budget suites and composed matrix; independent verdict PENDING |
| 4. Input/output validation | hostile bounds/canonical values and downstream leakage audit | Local evidence: model validation, redaction, telemetry tests; independent verdict PENDING |
| 5. Test-suite audit | false-green audit plus successful source mutation receipts | Harness committed; exact-head hosted receipts PENDING |
| 6. Spec/document audit | accepted Spec/Plan cross-check, stale/dangling/deferred-work audit, clickable evidence | This trace and README committed; independent verdict PENDING |

## Close invariants

- Exact-head public and governed hosted CI links belong in the N05 PR and planning issue after the
  head is frozen; historical PR runs are not substitutes.
- Independent review must bind to that same head and report severity counts.
- Every task and epic acceptance checkbox must have exact evidence before lifecycle action.
- This document does not authorize closing `#3296`, `#4093`, or `#3069`, merging a PR, bypassing
  protection, or beginning `#3070`.
