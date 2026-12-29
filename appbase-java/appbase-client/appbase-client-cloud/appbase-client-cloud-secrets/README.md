# Appbase Client Cloud Secrets

`appbase-client-cloud-secrets` is the provider-neutral reactive reference boundary for P02-E01
N03. It exposes `SecretResolver`, `SecretLocator`, `SecretPolicy`, and `SecretReference` without a
secret-value input, output, or getter. This increment supplies the deterministic neutral fake and
a shared provider contract suite; AWS, GCP, and Azure leaves remain subsequent N03 work.

## Dependencies and configuration

This module depends on Appbase cloud core/client core/core. Reactor Core arrives through client
core; `reactor-test` is test scope. A module-local Maven Enforcer rule rejects direct AWS, GCP,
Azure, Firebase, and service dependencies. Real leaves must adapt their SDKs toward this contract
without reversing that dependency direction.

A `SecretLocator` names exactly one tenant, connection, and secret with bounded safe identifiers.
`SecretPolicy` repeats the exact tenant/connection admission context and bounds reference cache
age to zero through one hour. Neither type accepts a provider URI or raw credential. The caller
supplies an exact version identifier to `resolveVersion`; it never falls back to current.

## Reference-only and reactive contract

`resolve` returns the current `SecretReference`, `resolveVersion` returns one exact version, and
`invalidate` clears the current-reference cache for one scoped locator. A reference contains only
the neutral locator and bounded version identifier; it is not a secret value or a provider URI.
Diagnostic strings omit coordinates and versions. Provider adapters must keep provider errors,
request metadata, credentials, and values out of returned models, logs, metrics, traces, and
failure messages. They must perform provider I/O asynchronously and defer work until demand.

The contract does not rotate secret material or expose a value retrieval method. Rotation occurs
within the provider/owner system; a subsequent version becomes visible after bounded cache expiry
or explicit invalidation. A fresh reference cache may bridge a provider outage for no longer than
the policy bound. An expired or invalidated cache fails closed with `PROVIDER_UNAVAILABLE` during
outage. Exact-version requests do not use the current-reference cache.

## Deterministic fake and shared suite

`InMemorySecretResolver` stores only version identifiers, never secret values. `publishVersion`,
`revokeVersion`, and `setUnavailable` are deterministic fixture controls. Its injected clock and
work counter let `SecretResolverContractTest` prove version/rotation behavior, outage/cache
expiry, tenant/connection isolation, exact-version failure, invalidation, and cancellation before
demand. Provider leaf tests must extend the same test-jar suite using their own controlled backend.

## Evidence and applicability

The source/test slice has no managed provider account, Docker service, or emulator dependency.
Canonical hosted CI owns compile, unit, Checkstyle, inventory, DCO, and licence evidence. Actual
AWS/GCP/Azure secret-store conformance, managed outage/rotation and tenant-bound execution,
service integration, and task/epic closure remain `NOT_MEASURED` or incomplete until later leaves
and applicable environments exist. This module does not change the separate managed Entra
`NOT_MEASURED` status.
