# appbase-client-cloud-serverless-invoke

The **provider-neutral serverless function invocation client** for Appbase (P02-E02): one
reactive contract for invoking AWS Lambda, Google Cloud Functions, and Azure Functions, without
leaking any provider SDK type into the public contract. Sibling to `appbase-client-cloud-aws` (the
non-serverless cloud-client family) and to `appbase-client-cloud-serverless-runtime` (P02-E03 --
*running* Appbase on serverless, not *invoking* a remote function; see that module's own README
for the distinction). Runtime work is explicitly out of this epic's scope (Spec "Boundaries").

## Scope (N01 of this epic)

This module currently ships the neutral models, the two-argument contract, and the explicit
dispatch-state machine. Leaf implementations (AWS Lambda N02, Google Cloud Functions N03, Azure
Functions N04) and the shared cross-provider conformance kit (N05) are later tasks in this epic
and are not in this module yet.

- `FunctionInvoker` -- the one contract this epic ships: `Mono<InvokeResult> invoke(FunctionRef,
  Payload)`. Two arguments only; deadline/cancellation come from the returned `Mono`'s own
  subscription/context and leaf configuration, never from a third argument.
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
  leaf's real, mode/generation-specific limit is expected to be stricter than this), allow-listed
  content metadata, and an optional caller idempotency key.
- `DispatchState` / `InvokeResult` -- the explicit four-state outcome (`NOT_DISPATCHED`/
  `ACCEPTED`/`COMPLETED`/`OUTCOME_UNKNOWN`) that makes the no-default-retry rule honest: a caller
  can always tell "definitely did not happen" from "may have happened, cannot be proven either
  way," and the latter is never silently retried. `InvokeResult` is constructible only through its
  per-state factory methods, so a result can never claim a response for a non-`COMPLETED` state.
- `FunctionInvocationException` -- the typed failure channel, extending the shared
  `CloudClientException` base (substituting a `FunctionRef` for a `CloudCredentialReference`, since
  no credential reference is in scope at invoke time) with the same sanitization discipline: never
  re-embeds a cause's own message, never carries a `Payload` body.

## No automatic post-dispatch application retry by default

This is a correction the merged Plan makes explicit, not a convenience default: an implementation
may retry only a *proven* pre-dispatch transport failure (nothing was sent), or when the caller
supplied a `Payload` idempotency key and the selected target contract proves that key is
propagated and deduplicated by the provider. Provider-managed retries and duplicate-delivery
behavior are reported/documented separately and are never represented by this contract as Appbase
at-most-once execution -- building automatic post-dispatch retry as a default would risk duplicate
execution of a non-idempotent remote function (e.g. double-charging, double-sending) on an
ambiguous outcome.

## Credentials and clients

Per Spec AC4, this epic consumes the existing Phase-02 core cloud conventions in
`appbase-client-cloud-core` (`CloudProvider`, `CloudCredentialReference`, `CloudClientFactory<T>`,
`CloudClientException`) rather than inventing its own. Those conventions are already present on
`develop`; the leaves that build provider-specific clients from them (N02-N04) do not require
`#3072`'s own still-in-progress additional SPI leaves (object store, secrets, pub/sub, etc.) --
only the shared core contract layer, which this module already depends on.

## Stacktest / Docker applicability

Not applicable at N01: this task ships pure, in-process neutral models and validation with no
network dependency. A module-owned `infra/docker/` backend, and any applicable local emulator use,
is relevant to the provider leaves (N02-N04) that actually call a provider SDK or emulator, not to
this one.
