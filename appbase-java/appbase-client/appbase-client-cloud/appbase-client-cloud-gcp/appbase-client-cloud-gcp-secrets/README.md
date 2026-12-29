# Appbase Client Cloud GCP Secrets

`GcpSecretManagerResolver` adapts Google Secret Manager version metadata to the neutral,
reference-only `SecretResolver` contract. A trusted caller maps each tenant-scoped neutral
locator to one exact GCP secret resource name. The adapter returns only a neutral locator and
numeric version ID. It calls `getSecretVersionCallable`, which returns metadata, and never calls
`accessSecretVersion` or returns secret payloads.

Current resolution asks for the provider's `latest` version alias, checks the returned resource
name and `ENABLED` state, and stores only the resulting reference in a bounded local cache.
Exact-version resolution requires a positive numeric version and bypasses the cache. Invalidation
fences stale in-flight fetches. Missing bindings, wrong tenant/connection policy, malformed
metadata, and disabled versions fail closed. Provider exceptions are converted to sanitized
neutral errors without provider resource names or causes.

The injected `SecretManagerServiceClient` owns credentials, endpoint, transport, retry settings,
and lifecycle. The adapter neither constructs nor closes it. The SDK call is initiated only when
the subscriber requests data, and cancellation cancels its future. A deterministic metadata
backend runs the neutral shared conformance suite without GCP credentials. The module has no
local Docker backend or stacktest service; managed GCP rotation, outage, and tenant evidence is
`NOT_MEASURED` until a separate authorized account run.
