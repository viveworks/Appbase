# Appbase AI

`appbase-ai` provides provider-neutral reactive and blocking chat contracts, budget enforcement,
redaction, telemetry boundaries, and OpenAI/Anthropic leaves. Applications select one provider leaf
and wrap it with governance; provider SDK objects, credentials, prompts, and completions do not cross
the public model boundary.

## Select an API style and provider

- Reactive applications use `ChatModel`, `GovernedChatModel`, and `BudgetingChatModel` from
  `appbase-ai-core`.
- Standard/blocking applications use the corresponding `BlockingChatModel` governance decorators
  from `appbase-ai-core-blocking`.
- Use `appbase-ai-openai` or `appbase-ai-anthropic` as the single leaf. Provider credentials belong
  only in that leaf's injected transport/client configuration; never place them in `ChatRequest`
  metadata or telemetry dimensions.

For the reactive chain, construct the decorators in this order:

```java
ChatModel budgeted = new BudgetingChatModel(
        providerLeaf, ledger, scope, estimator,
        BudgetOutcomeClassifier.conservativeDefault());
ChatModel governed = new GovernedChatModel(
        budgeted, new DefaultChatRedactor(), telemetry,
        allowedProviders, allowedModels);
```

The outer governance decorator validates and redacts requests before the inner budget decorator
reserves estimated usage and invokes the provider. Provider responses, stream chunks, and failures
are redacted before the caller observes them. Budget reconciliation consumes the provider's terminal
usage or a conservative failure/cancellation outcome exactly once.

## Configure budgets

`BudgetScope` identifies a tenant, principal, and named cost scope. `BudgetEstimator` produces the
pre-I/O reservation. `BudgetOutcomeClassifier.conservativeDefault()` releases only failures known not
to have reached billable work; unavailable, timeout, malformed, cancelled-without-terminal-usage, and
otherwise unknown outcomes keep their reservation charged as ambiguous.

`InMemoryBudgetLedger` is the deterministic reference implementation. Production deployments that
need process-independent durability must replace it with a `BudgetLedger` implementation that keeps
the same atomic contract:

1. atomically reserve by `BudgetKey` before provider I/O;
2. return/refuse duplicates without double charging;
3. reconcile the returned versioned reservation exactly once; and
4. preserve conservative charge accounting during concurrency and overflow.

Share the durable ledger across model instances serving the same scopes. Do not emulate a distributed
ledger by creating one in-memory ledger per request or node.

## Redaction and telemetry

`DefaultChatRedactor` redacts request messages, terminal responses, streaming content (including
secrets split across chunk boundaries), and safe failure surfaces. A redaction failure fails closed.
Keep `GovernedChatModel` outermost so no unredacted request reaches authorization or provider I/O and
no unredacted provider value reaches a caller.

`ChatTelemetryEvent` contains closed structural fields and numeric usage only. Bootstrap applications
bridge it through `AppbaseChatTelemetry`, which emits bounded allowlisted provider/model dimensions,
fixed operation/outcome dimensions, counters, timers, spans, and a constant log message. Unknown
dimension values collapse to `other`; prompts, completions, request IDs, errors, credentials, ambient
MDC, baggage, and raw provider metadata are excluded.

## Failure and cancellation semantics

- Authentication, authorization, invalid-request, throttling, and explicit provider cancellation are
  definitely non-billable under the conservative classifier and release the reservation.
- Timeout, provider-unavailable, invalid-response, unknown, empty completion, and stream completion
  without terminal usage are ambiguous and keep the estimate charged.
- Cancellation before terminal stream usage is ambiguous. Cancellation after a terminal usage-bearing
  chunk charges that actual usage.
- Provider failures exposed downstream retain only provider-neutral error code and retry guidance;
  the provider identifier is replaced and raw error text is never retained.

## Verification commands

Run the full repository unit/coverage gate:

```bash
./build.sh --mode develop
```

Run the composed reactive completion/stream scenarios only:

```bash
mvn -B -ntp -f appbase-java/appbase-ai/appbase-ai-core/pom.xml \
  -Dtest=GovernedAiFullChainTest test
```

Run the redaction/telemetry and provider-mapping mutation gates:

```bash
bash scripts/ci/ai-governance-mutation-test.sh
bash scripts/ci/ai-provider-mapping-mutation-test.sh
```

The hosted public contributor workflow runs all three gates. See
[`EPIC-CLOSE-EVIDENCE.md`](EPIC-CLOSE-EVIDENCE.md) for the acceptance trace, quality ledger, six-lens
record, and external-validation dispositions.
