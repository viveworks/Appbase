# appbase-client-cloud-serverless-invoke

The **provider-neutral serverless function invocation client** for Appbase (P02-E02): one
reactive contract for invoking AWS Lambda, Google Cloud Functions, and Azure Functions, without
leaking any provider SDK type into the public contract. Sibling to `appbase-client-cloud-aws` (the
non-serverless cloud-client family) and to `appbase-client-cloud-serverless-runtime` (P02-E03 --
*running* Appbase on serverless, not *invoking* a remote function; see that module's own README
for the distinction). Runtime work is explicitly out of this epic's scope (Spec "Boundaries").

## Scope (N01 of this epic)

This module ships the neutral models, the two-argument contract, the explicit dispatch-state
machine, **and** the shared N01 contract kit the merged Plan places at N01, not N05: the
structural base every leaf extends (`AbstractSequencedFunctionInvoker`) and the reusable sanitized-
telemetry assertion (`SanitizedTelemetryAssertions`, published as this module's `tests`
classifier). Leaf implementations (AWS Lambda N02, Google Cloud Functions N03, Azure Functions
N04) are later tasks in this epic and are not in this module yet; **N05 is where the exact,
unchanged kit this module already ships is run against those three real leaves** -- N05 does not
define the kit, it only proves it holds across providers.

- `FunctionInvoker` -- the one contract this epic ships: `Mono<InvokeResult> invoke(FunctionRef,
  Payload)`. Two arguments only; deadline/cancellation come from the returned `Mono`'s own
  subscription/context and leaf configuration, never from a third argument.
- `AbstractSequencedFunctionInvoker` -- the shared contract kit's structural half: an abstract
  `FunctionInvoker` base with a `final invoke()` that fixes, by construction, the exact
  `authorize()` -> `lookupClient()` -> `dispatch()` sequencing the merged Plan requires (a leaf
  cannot reorder, skip, or race them), calls `dispatch()` at most once per call (default
  no-retry), and mandatorily records a true post-dispatch cancellation's ambiguity itself in
  `possibleOutcomeUnknownFromCancellationCount()` -- not something an overridable hook can be
  skipped into omitting -- instead of pretending a cancelled caller can still receive an
  `InvokeResult`; an additive `auditPossibleDispatchDuringCancellation` hook remains available for
  a leaf's own telemetry channel, but recording the ambiguity itself was never that hook's
  responsibility. The state boundary itself is
  enforced by `dispatch()`'s return type, not merely documented: a leaf's `dispatch()` returns a
  `DispatchOutcome`, which has no factory for `NOT_DISPATCHED`, so a post-dispatch path cannot
  claim the provider was never called. It also enforces `FunctionInvoker#invoke`'s own
  exactly-one-result/normal-failure-through-`InvokeResult` contract even when a leaf's
  `dispatch()` misbehaves: a `dispatch()` that completes empty is turned into an error (a
  programming-contract violation, not a silent empty result), and a raw error from `dispatch()`
  propagates unchanged as `invoke()`'s own error signal, never silently wrapped into a fabricated
  `InvokeResult`. See its own javadoc for the full reasoning; see `SequencedFunctionInvokerTest`
  (and `DeduplicatingFunctionInvoker` for the idempotency proof) for the fake-boundary proof
  N02-N04 inherit unchanged by extending this class, including every dispatch-state transition,
  the production `invokeWithTimeout()` reusable mechanism -- not a test-only helper -- that turns
  a caller-applied timeout into an observable `NOT_DISPATCHED`/`OUTCOME_UNKNOWN` `InvokeResult`
  rather than a raw `TimeoutException`, using this class's own internal dispatch-phase state so
  even a leaf that never overrides the cancellation audit hook still gets a correctly mapped
  result, a proven (not merely asserted) pre-dispatch transport retry against the genuine
  `lookupClient()` boundary (not a renamed `authorize()` failure) to both failure and eventual
  success, the idempotency target-deduplication prerequisite proven against a real deduplicating
  (and a fail-closed non-deduplicating) fake target, and this invoker's own no-retry policy as
  distinct from whatever retry a provider manages internally.
- `DispatchOutcome` -- what a leaf's `dispatch()` may return: `accepted`/`completed`/
  `completedWithFailure`/`outcomeUnknown` only. There is deliberately no `notDispatched` factory,
  so `AbstractSequencedFunctionInvoker`'s "`NOT_DISPATCHED` means dispatch provably never ran"
  guarantee cannot be contradicted by a leaf's own `dispatch()` implementation.
- `SanitizedTelemetryAssertions` (test-jar `testkit` package) -- the shared contract kit's
  sanitized-telemetry half: one assertion (`assertNeverContains`) a leaf's own test reuses against
  its own `toString()`/`getMessage()` output, so a leaf does not have to invent this check itself.
- `FunctionRef` -- a provider-neutral pointer to one remote function: `CloudProvider` +
  `InvocationKind` + a leaf-opaque, `SafeIdentifiers`-shaped selector. Construction fails closed on
  an unsupported (provider, kind) pair via `InvocationKind.supportedFor`, so a GCP event-triggered
  target, an Azure non-HTTP admin/master-key invocation, or any non-direct AWS kind can never be
  represented at all, not merely rejected later inside a leaf.
- `InvocationKind` -- deliberately narrow: `DIRECT` (AWS Lambda) or `HTTP_TRIGGERED` (Google Cloud
  Functions / Azure Functions, authenticated HTTP triggers only). A leaf's own real routing/auth
  semantics behind a `FunctionRef`'s selector (AWS account/region/function and VERSION-vs-mutable-
  ALIAS qualifier; GCP URL/location/revision and ID-token audience; Azure app/slot/route and
  key-reference/managed-identity auth) are each leaf's own task (N02-N04), not this type's.
- `Payload` -- a bounded request body (`MAX_BODY_BYTES`, a provisional neutral ceiling matching the
  most restrictive of the three leaves' own synchronous limits -- see its own javadoc for why a
  leaf's real, mode/generation-specific limit is expected to be stricter than this) and an optional
  caller idempotency key. Content metadata is a genuinely bounded, allow-listed model, not a
  generic identifier-shaped map: only the finite keys in `Payload.ALLOWED_METADATA_KEYS`
  (`content-type`, `content-encoding`, `correlation-id`, each normalized by trim + lower-case) are
  ever accepted, entry count is therefore bounded by construction to that set's own size, and the
  aggregate UTF-8-encoded size of every key plus its value is separately bounded by
  `MAX_METADATA_TOTAL_BYTES` -- independent of, and tighter than, the per-value length bound alone.
- `DispatchState` / `InvokeResult` -- the explicit four-state outcome (`NOT_DISPATCHED`/
  `ACCEPTED`/`COMPLETED`/`OUTCOME_UNKNOWN`) that makes the no-default-retry rule honest: a caller
  can always tell "definitely did not happen" from "may have happened, cannot be proven either
  way," and the latter is never silently retried. `InvokeResult` is constructible only through its
  per-state factory methods, so a result can never claim a response for a non-`COMPLETED` state.
  `toString()` never echoes a response body or a raw provider request id.
- `FunctionInvocationException` -- the typed failure channel, extending the shared
  `CloudClientException` base (substituting a `FunctionRef` for a `CloudCredentialReference`, since
  no credential reference is in scope at invoke time) with the same sanitization discipline: never
  re-embeds a cause's own message, never carries a `Payload` body.

## Dependency and configuration

```xml
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-client-cloud-serverless-invoke</artifactId>
    <version>${appbase.version}</version>
</dependency>
<!-- test scope only, for a leaf's own contract-kit tests -->
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-client-cloud-serverless-invoke</artifactId>
    <version>${appbase.version}</version>
    <type>test-jar</type>
    <scope>test</scope>
</dependency>
```

There is no standalone configuration surface at N01: a leaf (N02-N04) is what a caller actually
configures and instantiates (its own real `CloudClientFactory`-built client, credentials, retry
policy); this module has nothing to wire up by itself.

## Invocation example (a leaf, sketched against the N01 contract kit)

This module ships no concrete leaf, so there is nothing to invoke standalone yet; the example
below is how a real leaf (N02's own eventual shape) extends the shared kit, and how a caller then
uses it -- both already provable today against the fake boundary `SequencedFunctionInvokerTest`
uses:

```java
final class LambdaFunctionInvoker extends AbstractSequencedFunctionInvoker {
    @Override
    protected Mono<FunctionInvocationException> authorize(FunctionRef ref, Payload payload) {
        // real IAM/credential check; Mono.empty() on success, see class javadoc
    }
    @Override
    protected Mono<FunctionInvocationException> lookupClient(FunctionRef ref, Payload payload) {
        // real AWS client/account/region/function-name resolution
    }
    @Override
    protected Mono<DispatchOutcome> dispatch(FunctionRef ref, Payload payload) {
        // the real Lambda SDK call, mapped to DispatchOutcome's per-state factories
    }
}

FunctionRef ref = new FunctionRef(CloudProvider.AWS, InvocationKind.DIRECT, "my-function");
Payload payload = new Payload("{}".getBytes(StandardCharsets.UTF_8), Map.of("content-type", "application/json"), null);
Mono<InvokeResult> result = new LambdaFunctionInvoker().invoke(ref, payload);
```

## No automatic post-dispatch application retry by default

This is a correction the merged Plan makes explicit, not a convenience default: an implementation
may retry only a *proven* pre-dispatch transport failure (nothing was sent), or when the caller
supplied a `Payload` idempotency key and the selected target contract proves that key is
propagated and deduplicated by the provider. Provider-managed retries and duplicate-delivery
behavior are the provider's own, reported/documented separately by each leaf, and are never
represented by this contract as Appbase at-most-once or exactly-once execution -- building
automatic post-dispatch retry as a default would risk duplicate execution of a non-idempotent
remote function (e.g. double-charging, double-sending) on an ambiguous outcome.

## Error and ambiguity table

| `DispatchState` | What it means | Safe to retry? |
|---|---|---|
| `NOT_DISPATCHED` | `authorize()`/`lookupClient()` failed, or the request was rejected before any provider call; the provider never saw it. | Yes -- nothing provider-side happened, proven by `AbstractSequencedFunctionInvoker`'s own call-order guarantee. |
| `ACCEPTED` | The provider acknowledged an asynchronous invocation; its own completion is not yet known to this call. | No, by default -- see idempotency-key exception above. |
| `COMPLETED` (no failure) | A terminal success response is known. | N/A -- already finished. |
| `COMPLETED` (with failure) | A terminal provider-reported function/transport error is known. | No, by default -- see idempotency-key exception above. |
| `OUTCOME_UNKNOWN` | Dispatch may have happened; the client cannot prove the remote outcome either way (a post-dispatch `invokeWithTimeout()` timeout, or a cancellation `AbstractSequencedFunctionInvoker` mandatorily recorded). | No -- this is exactly the ambiguous case the no-default-retry rule exists to protect. |

Reactive timeout and cancellation are not the same observable event; see `FunctionInvoker`'s own
javadoc for the full distinction, `AbstractSequencedFunctionInvoker#invokeWithTimeout` for the
reusable timeout mechanism, `AbstractSequencedFunctionInvoker#possibleOutcomeUnknownFromCancellationCount`
for the mandatory post-dispatch-cancellation record, and `SequencedFunctionInvokerTest` for the
proof that this record increments on a true cancellation even with the default no-op audit hook.

## Credentials and clients

Per Spec AC4, this epic consumes the existing Phase-02 core cloud conventions in
`appbase-client-cloud-core` (`CloudProvider`, `CloudCredentialReference`, `CloudClientFactory<T>`,
`CloudClientException`) rather than inventing its own. Those conventions are already present on
`develop`; the leaves that build provider-specific clients from them (N02-N04) do not require
`#3072`'s own still-in-progress additional SPI leaves (object store, secrets, pub/sub, etc.) --
only the shared core contract layer, which this module already depends on.

## Stacktest / Docker / emulator applicability (explicit limitation)

Not applicable at N01, and not deferred by omission: this task ships pure, in-process neutral
models, validation, and the structural/telemetry contract kit, with no network dependency and no
provider SDK on its classpath at all. There is no module-owned `infra/docker/` backend and no
emulator/stub command here, because there is nothing for one to emulate yet -- a leaf module
(N02-N04) is what actually calls a provider SDK or emulator (e.g. a local Lambda/Functions
emulator), and each leaf's own README states its own applicable command. N05's cross-provider
`appbase-stacktest` journey runs against those leaves, not against this module directly.
