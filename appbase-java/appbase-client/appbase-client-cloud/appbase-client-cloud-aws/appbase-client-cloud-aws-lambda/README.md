# appbase-client-cloud-aws-lambda

The **AWS Lambda leaf (N02)** of the provider-neutral serverless function invocation client
(P02-E02): `LambdaFunctionInvoker` extends N01's `AbstractSequencedFunctionInvoker` unchanged,
adding only what is specific to Lambda.

## Scope (N02 of this epic) -- first checkpoint

This checkpoint lands the leaf's core dispatch-mapping engine against an injected client seam, and
is explicitly **not yet** a complete N02: see "Explicit limitations, not silent omissions" below
for what a following checkpoint still owes.

Landed so far:

- `LambdaFunctionInvoker` -- extends `AbstractSequencedFunctionInvoker` (N01) unchanged. Stage
  ordering, default no-retry, the timeout/cancellation mechanisms are all inherited, never
  reimplemented. Adds: a Lambda-provider check (`authorize`), the asynchronous (Event) invocation's
  stricter payload bound -- `Payload`'s own neutral ceiling is 6 MiB, far looser than Lambda's real
  1 MiB asynchronous limit, so this leaf enforces the stricter bound itself, exactly the "a
  leaf's own real, mode/generation-specific limits... are expected to be stricter" case `Payload`'s
  own javadoc names -- and dispatch-outcome mapping for exactly two provider-response shapes (see
  "Error and ambiguity mapping" below).
- `AwsLambdaClient` -- the injected AWS client seam the task's scope names: an interface, not a
  concrete SDK type, so a fake implementation can stand in for tests exactly as
  `RecordingSequencedFunctionInvoker` stands in for a leaf in N01's own tests.
- `LambdaQualifier` -- a numbered version or a named, mutable alias, validated with the respective
  AWS grammars (aliases cannot be all numeric). Only two factories exist; neither is named or
  documented as "immutable" -- the merged Plan's `VERSION`/mutable `ALIAS` distinction is kept
  at the type's surface.
- `AwsLambdaThrottlingException` / `AwsLambdaRetryClassifier` -- a known, classified provider
  rejection (AWS's `TooManyRequestsException`) is mapped to a `DispatchOutcome`, never retried by
  this leaf itself; `AwsLambdaRetryClassifier` extends N01-core's `DefaultCloudRetryClassifier`,
  supplying classification knowledge to a caller's own shared retry wiring. The exception carries
  AWS's optional `retryAfterSeconds` hint through the result's failure cause, without triggering
  any leaf-owned automatic retry.
- `AwsLambdaRejectedException` -- the seam's typed proof of a non-throttling Lambda rejection with
  a provider request id. A timeout or broken connection must not use this type: the leaf maps any
  unclassified client-publisher error to `OUTCOME_UNKNOWN` without sending again.
- `LambdaFunctionInvokerTest` -- invocation-mode mapping (`REQUEST_RESPONSE` to `COMPLETED`,
  `EVENT` to `ACCEPTED` always), qualifier routing, both payload bounds (Payload's own neutral
  ceiling and this leaf's own stricter Event bound), a function's own reported error versus a
  known throttling rejection (both `COMPLETED` with failure, never conflated with an ambiguous
  outcome), a non-AWS `FunctionRef` rejected before any call, post-dispatch timeout and true
  cancellation proven to still work unchanged (inherited from the N01 kit, not reimplemented
  here), and secret redaction (the request's own payload and the function's own reported error
  classification never appear in any telemetry-bearing `toString()`).

## Error and ambiguity mapping

| Provider response shape | `DispatchState` | Notes |
|---|---|---|
| `REQUEST_RESPONSE` success | `COMPLETED` (no failure) | The function's own response payload. |
| `EVENT` acknowledged | `ACCEPTED` | Always, regardless of what the response otherwise reports -- the provider only confirms receipt. |
| Function's own reported error | `COMPLETED` (with failure) | A known, definitive outcome, not a transport failure. |
| Throttling (`AwsLambdaThrottlingException`) | `COMPLETED` (with failure) | A known provider rejection, carrying request id and optional `retryAfterSeconds` in the failure cause; no leaf-owned retry. |
| Other proven provider rejection (`AwsLambdaRejectedException`) | `COMPLETED` (with failure) | Typed only after an explicit provider rejection response with request id. |
| Unclassified client-publisher error (for example, connection reset) | `OUTCOME_UNKNOWN` | The request may have been delivered; no second send or raw reactive error. |
| Post-dispatch timeout / true cancellation | `OUTCOME_UNKNOWN` | Inherited unchanged from `AbstractSequencedFunctionInvoker#invokeWithTimeout` / `#possibleOutcomeUnknownFromCancellationCount`; not reimplemented by this leaf. |
| Pre-dispatch validation failure (wrong provider, oversized Event payload) | `NOT_DISPATCHED` | Nothing ever sent to the client. |

The current [AWS Invoke API](https://docs.aws.amazon.com/lambda/latest/api/API_Invoke.html)
specifies the 1 MiB asynchronous payload ceiling and the `TooManyRequestsException`
`retryAfterSeconds` hint. The [CreateAlias API](https://docs.aws.amazon.com/lambda/latest/api/API_CreateAlias.html)
specifies alias name characters and excludes all-numeric names; this leaf also applies Invoke's
128-character qualifier length limit.

## Explicit limitations, not silent omissions

This checkpoint's scope is deliberately bounded; none of the following is forgotten, each is a
named next step:

- **No real AWS SDK adapter yet.** `AwsLambdaClient` is this checkpoint's own seam; a
  `DefaultAwsLambdaClient` adapting the real `software.amazon.awssdk.services.lambda.LambdaAsyncClient`
  (converting its `CompletableFuture` return type via `Mono.fromFuture`) is a deferred follow-up.
  Neither `AwsLambdaClient` nor `LambdaFunctionInvoker` needs to change when it lands.
- **One invoker, one function/qualifier/invocation-type target**, fixed at construction, not
  per-call -- a deliberate scoping choice for this checkpoint, not yet reconciled against whether
  the merged Plan expects per-call qualifier selection.
- **Real SDK error classification is still deferred with the adapter.** This checkpoint's seam
  distinguishes proven Lambda rejection from ambiguous transport break. The future SDK adapter
  must construct typed rejection exceptions only after a provider response proves rejection;
  unknown network errors must stay unclassified and therefore map to `OUTCOME_UNKNOWN`.
- **No DI/configuration wiring, no Guice module, no `CloudClientFactory`-built real client, no
  stacktest/IT suite against a real or emulated Lambda.** `appbase-client-cloud-aws-s3`'s own
  `*ClientsService`/`*ClientsServiceGuiceModule`/configuration-class pattern is the natural
  template for this; not yet applied here.
- **No module-root "Stacktest / Docker / emulator applicability" section of its own yet** --
  this leaf will eventually need either a real local-Lambda-emulator command or its own explicit
  "not applicable" disposition, matching N01's own convention; not yet written, since the real
  client adapter and DI wiring above come first.
