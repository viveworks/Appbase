# P01-E3071 Multi-cloud AI Model Serving close evidence

This ledger is the durable N05 evidence index for epic `#3071`. It records anchors rather than
replacing exact-head hosted CI, independent review, task lifecycle, or owner close authority.
All work for this epic lands on one canonical epic-integration branch and one epic PR,
`viveworks/Appbase#70`, to `develop` -- there is no separate merged-PR trail to cite per task, so
this trace cites commits on that one PR instead.

Scope note: this reactor (`appbase-client-cloud`) holds the epic's three real leaves (N02
Bedrock, N03 Vertex AI, N04 Azure OpenAI) and their shared `appbase-client-cloud-core`
convention test, but not N01's own boundary module, which lives one level up at
`appbase-java/appbase-ai/appbase-ai-core-cloud` (outside this reactor, by the dependency-boundary
design `CloudBoundaryDependencyConventionTest` enforces). This reactor also carries an unrelated
sibling, `appbase-client-cloud-storage-objectstore`, which this epic does not touch.

## Acceptance trace

| Epic acceptance criterion | Implementation and proof |
|---|---|
| **AC1** -- each leaf obtains provider credentials/clients only through Cloud-owned contracts | N01 (`badee914f`) defines and tests the boundary (`AiCloudClientScope`, `AiCloudCallDeadline`, `CloudToAiFailureTranslator`); N02 Bedrock (`2ba5916da`), N03 Vertex AI (`59854c4cf`), and N04 Azure OpenAI (`8185ce64f`) all exercise it -- injected `AiCloudClientScope`, no credential discovery, no raw client construction. N05's provider-swap stacktest (`46d88e8c0`; compiled only until genuine hosted execution was wired in by the H1 fix at `7bc8541e`, see Quality ledger below) additionally proves all three are interchangeable through the one shared `ChatModel` interface, over the same boundary. |
| **AC2** -- requests/streaming/usage/redaction/telemetry satisfy the AI shared contract suite | N01 ships the shared `AiCloudBoundaryContractTest` kit. N05 closes the gap the epic's own AC ledger had flagged: all three leaves are now wired directly into that shared kit, not only their own narrower fixture suites -- `BedrockChatModelContractTest`, `VertexAiChatModelContractTest`, `AzureOpenAiChatModelContractTest` (commit `5076dda51`). N05's governance composed-chain stacktest (`23414211a`; same compiled-only-until-`7bc8541e` history as the provider-swap stacktest above) separately proves `GovernedChatModel` -- redaction, telemetry -- composes correctly over each real leaf, not only a synthetic provider. |
| **AC3** -- dependency analysis proves no leaf reimplements credential discovery, retry policy, or SDK construction | N01's `CloudBoundaryDependencyConventionTest` scans the `appbase-ai` reactor the leaves sit outside of, by design. N05 closes the gap the epic's own AC ledger had flagged -- the leaves themselves are now scanned directly, by a new leaf-scoped `CloudLeafDependencyConventionTest` under `appbase-client-cloud-core` (commit `60d5e38c2`), against a forbidden-source/forbidden-dependency list specific to what a leaf must never reimplement (raw credential providers, raw HTTP transports, a retry/circuit-breaker library of its own). |
| **AC4** -- provider failures map to stable, secret-safe AI error semantics | N01's `CloudToAiFailureTranslator`/`ChatProviderException` (cause-free by construction); exercised per-leaf since N02-N04. N05 additionally proves this for all three leaves at once, two ways: the shared kit's own `PLANTED_SECRET` leak-proof, now run against all three leaves (commit `5076dda51`), and a real wire-mapping mutation harness killing 9 mutants -- chunk-content, token-usage, and authorization-vs-authentication-error mapping, three per leaf (commit `9ed6f52b8`, `scripts/ci/ai-cloud-provider-mapping-mutation-test.sh`). |
| **AC5** -- full applicable build green (unit/integration/stacktest/emulator) | Confirmed green at each N01-N04 node's own exact head (see those Final-approval sections in the PR body). Re-confirmed at each of N05's bounded commits' own exact heads through the H1 fix at `7bc8541e` -- see **N05 hosted CI record** below, including the raw-log proof that the provider-swap/governance stacktest class genuinely executes (not merely compiles) as of that head. |
| **AC6** -- six-lens security/quality review | Not yet run. **PENDING** -- see **Terminal six-lens record** below; this document does not self-certify that gate. |
| **AC7** -- native sync method per leaf, dual-API conformance via `BlockingChatModel` | Out of scope for N05 by EA's own directive; blocked on this epic's own N06, not started here. |

## N05 composed-chain matrix

`MultiCloudChatModelProviderSwapStackTest` (`appbase-stacktest`) and `AiCloudBoundaryContractTest`
(run per leaf) together compose the real outer layers over each real leaf's `ChatModel`, stub
transport only -- no Docker backend applies to these remote managed APIs.

| Outcome | Bedrock | Vertex AI | Azure OpenAI |
|---|---|---|---|
| Success, `complete()` | provider-swap stacktest + own `*ChatModelTest` | provider-swap stacktest + own `*ChatModelTest` | provider-swap stacktest + own `*ChatModelTest` |
| Success, `stream()` | own `*ChatModelTest` (content-iteration path reviewed/compiled, not executed -- disclosed, pre-existing) | own `*ChatModelTest` (same disclosed gap) | own `*ChatModelTest`, full content-iteration exercised end to end |
| Sync client-acquisition failure | `AiCloudBoundaryContractTest` via `BedrockChatModelContractTest` | via `VertexAiChatModelContractTest` | via `AzureOpenAiChatModelContractTest` |
| Async/mid-call failure | `AiCloudBoundaryContractTest`, both call styles | same | same |
| Hanging call bounded by deadline and cancelled, `complete()` | `AiCloudBoundaryContractTest` | same | same |
| Hanging call bounded by deadline and cancelled, `stream()` | `AiCloudBoundaryContractTest` | same | same |
| Governance composition (redaction before the leaf, bounded telemetry) | governance composed-chain stacktest | same | same |

## N05 mutation ledger

The hosted harness (`scripts/ci/ai-cloud-provider-mapping-mutation-test.sh`) requires every
selector to match exactly once, restores the original source after each mutant, and fails if any
mutant survives.

| Mutant | Source boundary | Killing suite |
|---|---|---|
| `bedrock-chunk-content` | `BedrockChatModel` response-message mapping | `BedrockChatModelTest` |
| `bedrock-token-usage` | `BedrockWireMapper` usage mapping | `BedrockChatModelTest` |
| `bedrock-authorization-error` | `BedrockChatModel` HTTP-403 error-code mapping | `BedrockChatModelTest` |
| `vertexai-chunk-content` | `VertexAiChatModel` response-message mapping | `VertexAiChatModelTest` |
| `vertexai-token-usage` | `VertexAiWireMapper` usage mapping | `VertexAiChatModelTest` |
| `vertexai-authorization-error` | `VertexAiChatModel` HTTP-403 error-code mapping | `VertexAiChatModelTest` |
| `azure-openai-chunk-content` | `AzureOpenAiChatModel` response-message mapping | `AzureOpenAiChatModelTest` |
| `azure-openai-token-usage` | `AzureOpenAiWireMapper` usage mapping | `AzureOpenAiChatModelTest` |
| `azure-openai-authorization-error` | `AzureOpenAiChatModel` HTTP-403 error-code mapping | `AzureOpenAiChatModelTest` |

The separate, earlier N01 kit-level mutation proof (shared `AiCloudBoundaryContractTest` kit
itself) is not re-ledgered here; this table covers only the N05 leaf-specific wire-mapping
harness added this increment.

## Quality ledger

| Risk | Control | Regression evidence | Disposition |
|---|---|---|---|
| A leaf reimplements credential discovery, a raw HTTP transport, or its own retry/circuit-breaker library | `CloudLeafDependencyConventionTest` forbidden-source and forbidden-dependency scan, scoped to the three live leaves | non-vacuous scan plus fixture-based mutant-detection self-tests (`theScannerActuallyDetectsAForbiddenReferenceInAFixture`, etc.) | MEASURED in hosted unit CI |
| A provider failure leaks a raw secret through its cause chain | `ChatProviderException`'s cause-free constructor; shared kit's `PLANTED_SECRET` proof across all three leaves | `AiCloudBoundaryContractTest` via all three `*ChatModelContractTest` classes | MEASURED in hosted unit CI |
| A hanging provider call is never bounded or never actually cancels upstream | `AiCloudCallDeadline`; shared kit's deadline/cancellation tests for both `complete()` and `stream()` | same three contract-test classes | MEASURED in hosted unit CI |
| Wire-mapping regression in chunk content, token usage, or authorization-vs-authentication error code, per leaf | each leaf's own wire mapper/model, proven by a real mutation harness | `ai-cloud-provider-mapping-mutation-test.sh`, 9/9 mutants killed on hosted CI | MEASURED in hosted mutation gate |
| `GovernedChatModel` composes incorrectly, or not at all, with a real Cloud leaf (as opposed to only a synthetic provider) | governance composed-chain stacktest, one real leaf's `ChatModel` per assertion | `governedChatModelComposesOverEachRealLeafRedactingTheRequestBeforeDelegating` | **Historical correction (H1, native review `6496177049`): compiled but unexecuted** through commit `8ab18b6d7` -- `appbase-stacktest`'s own default surefire run is skipped under `develop-profile`, the hosted `stacktest` job invokes the unrelated `StackTestMain`, and the module's `status-regressions-fast` surefire whitelist (the one mechanism that does run an infrastructure-free test there) omitted this class. **First genuinely executed, 2/2 passing, after the `status-regressions-fast` wiring fix at commit `7bc8541e`** (`maven-unit-tests`, run `51586692188`, job `159443587718`: `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0`). MEASURED in hosted CI as of `7bc8541e`, not before. |
| The three leaves are not actually interchangeable behind the shared `ChatModel` interface | provider-swap journey stacktest | `theSameCallingCodeCompletesAcrossBedrockVertexAiAndAzureOpenAi` | **Historical correction (H1, native review `6496177049`): compiled but unexecuted** through commit `8ab18b6d7`, for the same reason as the row above. **First genuinely executed, 2/2 passing (both methods of the same class), after the `status-regressions-fast` wiring fix at commit `7bc8541e`** (`maven-unit-tests`, run `51586692188`, job `159443587718`). MEASURED in hosted CI as of `7bc8541e`, not before. |
| 401/`AUTHENTICATION` error-code branch, per leaf | none added this increment | none of the three leaves' own unit suites exercise it (only 403/`AUTHORIZATION` is tested); confirmed by inspection while selecting mutation targets, not newly introduced by N05 | NOT_MEASURED; a real, disclosed pre-existing gap, left as-is -- out of this bounded increment's scope |
| `stream()`'s successful content-iteration path, Bedrock and Vertex AI | reviewed and compiled this epic, not exercised by an executed test (each module's own README, since N02/N03) | none added this increment | NOT_MEASURED; disclosed, pre-existing, non-blocking limitation carried forward unchanged |
| Real provider account availability/latency/cost | no credentials or billed calls anywhere in this epic's CI | no external endpoint in scope; the provider-swap stacktest's external/real-account row is explicitly `NOT_MEASURED`, not reported green | NOT_MEASURED; operational validation belongs to credential-owning deployment, consistent with sibling epic `#3069`'s own precedent |
| Bedrock embedding-model (`BedrockEmbeddingModel`) cross-leaf interchangeability | N02's own `BedrockEmbeddingModelTest` (5/5) covers it in isolation; no other leaf offers embedding this increment, so no cross-leaf embedding journey exists to add | N/A to the provider-swap journey -- the Spec never required embedding parity across leaves this increment | NOT_MEASURED for a cross-leaf journey; N/A, not a gap |

## N05 hosted CI record

Each bounded N05 commit was pushed individually and confirmed terminal green (or green on all
jobs observed to completion) on `viveworks/Appbase#70` before the next commit began, consistent
with this epic's established CI-red-recovery precedent:

| Commit | Content | Hosted CI |
|---|---|---|
| `5076dda51` | Wire all three leaves into the shared `AiCloudBoundaryContractTest` kit | terminal green |
| `60d5e38c2` | Leaf-scoped `CloudLeafDependencyConventionTest` (AC3) | terminal green (confirmed at exact head, PR reconfirmed OPEN/MERGEABLE) |
| `9ed6f52b8` | Leaf wire-mapping mutation harness, 9/9 mutants killed (AC4) | terminal green, including `build + unit tests + coverage` (30m8s) |
| `3c6109b17` | All three leaf READMEs brought to the Release-1 documentation standard | own dedicated run `cancelled` (superseded by the next push before completion, confirmed via `vw-gh run view`); this diff's own correctness is instead covered transitively by the next commit's terminal-green `maven-compile` run, which compiles the accumulated tree including these README changes |
| `46d88e8c0` | Provider-swap journey stacktest | `maven-compile`, `maven-unit-tests`, `stacktest` (9m21s), `config-wizard-console` all passed at this exact head; this head's own `build + unit tests + coverage` run was `cancelled` (superseded by the next push before completion, confirmed via `vw-gh run view`) -- covered transitively by the next commit's own green run on the accumulated tree |
| `23414211a` | Governance composed-chain stacktest | terminal green at this exact head -- every check passed, including `build + unit tests + coverage` (25m25s), `maven-compile`, `maven-unit-tests`, `stacktest` (10m6s), `config-wizard-console`, `api-inventory`, `dependency-review`, `signoff`, and the `n01-n02/n03/n04/n05-*-evidence` rows; `live-l04-kafka-zookeeper`/`live-l10-config-wizard-playwright`/`release-profile-rehearsal` remain environment-gated `skipping`, consistent with every prior N-node. PR#70 reconfirmed `OPEN`/non-draft/`MERGEABLE` at this head. **Historical correction: the `stacktest` job named here runs `StackTestMain`, an unrelated entry point, and never executed `MultiCloudChatModelProviderSwapStackTest` at this or any prior N05 head -- see the H1 fix row below.** |
| `8ab18b6d7` | `EPIC-CLOSE-EVIDENCE.md` itself (this document, prior version) | no source changed; carried forward the now-corrected "MEASURED in hosted stacktest" claim, which native review `6496177049` (H1, `C0/H1/M0/L0`, `CHANGES_REQUESTED`) found false at this exact head: `MultiCloudChatModelProviderSwapStackTest` compiled but never executed through this head |
| `7bc8541e` | **H1 fix**: add `MultiCloudChatModelProviderSwapStackTest` to `appbase-stacktest/pom.xml`'s `status-regressions-fast` surefire includes -- the one mechanism that actually runs an infrastructure-free test under `develop-profile` despite this module's own default `skipTests=true` there | terminal green at this exact head on every check. Verified from the **raw** `maven-unit-tests` job log (run `51586692188`, job `159443587718`), not the conclusion alone: `[INFO] Running com.viveworks.appbase.stacktest.ai.MultiCloudChatModelProviderSwapStackTest` followed by `[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: 0.788 s -- in com.viveworks.appbase.stacktest.ai.MultiCloudChatModelProviderSwapStackTest` -- both of the class's two `@Test` methods genuinely executed and passed. `build + unit tests + coverage` also passed (34m42s, run `51586692390`). PR#70 reconfirmed `OPEN`/non-draft/`MERGEABLE` at this head. |

This table is this lane's own observation of hosted run conclusions, by job log and headSha where
checked, not a substitute for an independent reviewer re-confirming the same exact head.

## Terminal six-lens record

This section is completed against the exact N05 head. Until a verdict and exact-head run links
replace the pending entries, it is evidence structure only and must not be described as a passed
gate.

| Lens | Terminal evidence required | Current record |
|---|---|---|
| 1. Red-team / exploit-first | actor to action to impact attacks against the whole built multi-cloud AI surface; mandatory diff security floor | PENDING exact-head independent review |
| 2. Secure-code review | OWASP/CWE-grounded secret, injection, bounds, race, dependency, and error-surface audit, across all three leaves | PENDING exact-head independent review |
| 3. Business logic and flow | per-leaf failure/retry/deadline-cancellation state transitions attacked for replay, concurrency, cancellation, and partial completion; provider-swap interchangeability itself re-examined | Local evidence: shared-kit contract suites per leaf, provider-swap and governance composed-chain stacktests; independent verdict PENDING |
| 4. Input/output validation | hostile bounds/canonical values and downstream leakage audit, per leaf's own wire mapping | Local evidence: per-leaf model/wire-mapper tests, shared-kit secret-leak proof, mutation ledger; independent verdict PENDING |
| 5. Test-suite audit | false-green audit plus successful source mutation receipts, across all three leaves | Harness committed (9/9 mutants killed on hosted CI); exact-head hosted receipts PENDING independent re-confirmation |
| 6. Spec/document audit | accepted Spec/Plan cross-check, stale/dangling/deferred-work audit, clickable evidence | This trace and the three leaf READMEs committed; independent verdict PENDING |

## Close invariants

- Exact-head public and governed hosted CI links belong in the N05 PR body after the head is
  frozen; historical PR runs are not substitutes.
- Independent review must bind to that same head and report severity counts.
- Every task and epic acceptance checkbox must have exact evidence before lifecycle action.
- This document does not authorize closing `#3357`, `#3348`, `#3350`, `#3352`, `#3355`, or
  `#3071`, merging PR `viveworks/Appbase#70`, bypassing protection, or beginning N06.
