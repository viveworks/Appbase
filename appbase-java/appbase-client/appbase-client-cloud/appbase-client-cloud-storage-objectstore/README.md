# Appbase Client Cloud Storage Object Store

Provider-neutral object-store SPI (architecture doc §2.1, P02-E01-T02): one accessor contract
that an S3, GCS or Azure Blob leaf each implement identically, so swapping a deployment's
object-store leaf is a dependency/config change, never a caller-code change.

## What this module provides

| Concern | Type |
|---|---|
| Object metadata (as returned by `list`) | `Blob` |
| An inclusive byte range for a ranged `get` | `ByteRange` |
| Conditional/versioned writes | `PutCondition` |
| Cursor-based listing | `ListCursor`, `ListPage` |
| Multipart upload handle and part receipt | `MultipartUpload`, `MultipartPart` |
| Policy-bearing object staging | `MaterializationRequest`, `MaterializationAdmission`, `MaterializationPolicy`, `MaterializationLease`, `MaterializationLeaseManager`, `MaterializationLeaseException` |
| Sanitized durable admission audit | `MaterializationAuditEvent`, `MaterializationAuditSink` |
| Tenant-scoped provider-leaf acquisition | `ObjectStoreClientFactory` |
| The accessor contract every leaf implements | `ObjectStoreAccessor` |
| Sanitized failure type | `ObjectStoreException` (extends `appbase-client-cloud-core`'s `CloudClientException`) |
| The neutral fake every leaf's own test also runs against | `InMemoryObjectStoreAccessor` |
| The shared behavioral suite every leaf's test extends | `ObjectStoreAccessorContractTest` (published as this module's `tests` classifier) |

## What this module is not

- **Not a provider SDK dependency.** This module has zero AWS/GCP/Azure SDK classes on its
  classpath -- the delivered S3 compatibility adapter, GCS leaf, and Azure Blob leaf depend on
  this module and on `appbase-client-cloud-core`, never the reverse.
- **Not a provider leaf.** The neutral contract now covers conditional/versioned writes, cursor
  pagination, and multipart begin/part/complete/abort. The S3, GCS, and Azure Blob adapters bind
  that contract and share the provider-leaf conformance suite tracked by
  navaneeth-mysore/Appbase#4085.
- **Not a health checker.** `appbase-service-core`'s existing `S3HealthChecker` stays exactly where
  it is, and any GCS/Azure counterpart belongs at that same service layer. Active
  provider-specific probes depend on the relevant client module; this module, one layer below,
  never depends back up into `appbase-service-core`.

## Streaming shape

`put`'s `content` parameter is `Flux<ByteBuffer>` -- a backpressure-aware streaming upload
source, matching how every target provider's own async SDK accepts an upload body (S3
`AsyncRequestBody`, GCS's resumable upload stream, Azure Blob's Flux upload overloads).

`get`'s result is `Mono<InputStream>`, matching architecture doc §2.1's interface-shape table
exactly. This is the same "reactive handle onto a blocking resource" pattern
`AbstractReactiveAccessor.monoFromBlocking` already documents elsewhere in Appbase: obtaining the
stream (resolving the range/condition, opening the connection) is the part made reactive; the
`InputStream` itself, once obtained, is read synchronously like any other JDK stream.

Multipart uploads are explicit sessions. Parts are numbered and streamed with bounded demand;
the object is not visible until `completeMultipartUpload` atomically publishes a strictly ordered
receipt list. Each receipt holds a redacted opaque completion coordinate rather than an S3-only
etag: S3 uses its part etag, Azure uses its block id, and GCS uses its committed-offset token.
Cancelling or failing an in-flight part starts abort; `abortMultipartUpload` is idempotent and
does not complete until in-flight parts are cancelled/drained, so late provider success cannot
resurrect an aborted session. Closing an accessor applies the same abort-and-drain protocol to
every active session. The write condition is re-evaluated at completion, preventing a long-running
upload from overwriting a newer object after its version changed.

The contract is intentionally finite: every non-final completed part is at least 5 MiB, each part
is at most 8 MiB, each multipart object is at most 64 MiB, and at most 16 part publishers buffer
concurrently per accessor. The neutral fake additionally admits at
most 128 active sessions with a 15-minute TTL. It retains bounded chunks instead of an unbounded
`ByteArrayOutputStream`; exceeding a byte bound aborts the session and fails closed. Real provider
leaves stream directly into their SDK while enforcing the same portable boundary.

## Object materialization leases

Downstream cloud services never receive an S3/GCS/Blob URI or construct a duplicate storage
client. They submit a `MaterializationRequest` naming a tenant, exact source identity/version, purpose/consent,
target provider/region and bounded TTL to the object-store-owned `MaterializationLeaseManager`.
The manager authorizes the tenant, enforces same-region/cross-region policy, encrypts and audits
the staging operation, and returns a `MaterializationLease` containing only a narrow opaque
bearer capability, provider, region, expiry and fencing generation. A provider leaf resolves that
reference internally. Renewal rotates the capability and advances the generation; an old
generation cannot resolve, renew or release the replacement lease. The absolute term remains
capped at 24 hours from acquisition.

`withLease` binds success, failure, deadline and local cancellation to distinct cleanup reasons.
Cancellation cleanup is subscribed as asynchronous resource cleanup and continues after the
caller stops waiting; it does not claim that unrelated remote provider work was terminated.
Cleanup failure never masks the original provider-operation error; after a successful provider
operation, inability to prove cleanup remains subscriber-visible. `MaterializationLeaseException`
provides stable conflict, authorization, stale/expired, cleanup-pending and outcome-unknown
classifications without copying sensitive coordinates into its message.
Implementations additionally schedule TTL cleanup, make release idempotent, and delete both the
staged content and opaque-reference mapping. Lease and request diagnostics redact object,
consent, and opaque-reference values.

Before acquisition, `MaterializationAdmission` selects an exact tenant configuration through the
provider-neutral `MaterializationPolicy` port and requires durable acceptance by a
`MaterializationAuditSink`. Missing tenant configuration fails closed. Provider, region, purpose,
requested term, and cross-region permission are deployment configuration rather than hardcoded
choices; cross-region work requires approval in both the request and the selected policy. Audit
events retain only stable outcomes and a one-way fingerprint over tenant, source identity/version,
provider/region, and purpose. They never retain raw tenant/source values or policy configuration,
provider URIs, credentials, consent references, or provider failure payloads.

`ObjectStoreClientFactory` is the single acquisition seam used by callers. It requires one leaf
factory for each closed `CloudProvider`, dispatches the exact tenant-scoped credential reference,
and never caches or exposes provider SDK clients. Missing leaves and null-returning leaves fail
closed, while each provider factory remains responsible for resolving its own credential material.

```java
ObjectStoreAccessor accessor = objectStoreClientFactory.createClient(credentialReference);

accessor.put("upload-report", "reports/2026-12.csv", Flux.just(chunk1, chunk2))
        .then(accessor.get("fetch-report", "reports/2026-12.csv"))
        .map(this::readFully)
        .subscribe();
```

## Test kit

A leaf's own live test extends the focused shared provider contract instead of re-deriving it:

```java
class ReactiveS3AccessorIT extends ObjectStoreLeafConformanceTest {
    @Override
    protected ObjectStoreAccessor accessor() {
        return configuredAccessor;
    }
}
```

`ObjectStoreAccessorContractTest` remains the exhaustive deterministic state-machine contract;
`ObjectStoreLeafConformanceTest` is the smaller reusable live-backend subset bound by the S3,
GCS, and Azure Blob leaves. `InMemoryObjectStoreAccessor` dogfoods the exhaustive contract in
`InMemoryObjectStoreAccessorTest` and is available to modules that need an object store without a
provider leaf on the classpath.

## Stacktest / Docker applicability

None in this neutral module. It has no provider SDK, network calls, or container dependency --
`InMemoryObjectStoreAccessor` is a plain in-memory `ConcurrentHashMap`. The S3 leaf has hosted
S3-compatible emulator evidence in addition to focused SDK-boundary coverage. GCS and Azure Blob
have focused hosted-CI SDK-boundary evidence; their managed live-provider rows are credential
gated and are formally **NOT_MEASURED** in ordinary CI. Their leaf READMEs name the exact
environment variables and managed verification commands.

## Configuration

This module has no Spring configuration of its own. A deployment supplies an immutable exact
tenant-to-`MaterializationPolicyConfiguration` map to `ConfiguredMaterializationPolicy` and wires
its durable `MaterializationAuditSink`; missing tenant entries and empty allowlists deny by default.
A leaf module separately wires its accessor bean using this module's types plus
`appbase-client-cloud-core`'s `CloudClientFactory`/`CloudCredentialReference`.

## Tests

- `BlobTest`, `ByteRangeTest` -- model-type validation and equality.
- `PutConditionTest`, `ListCursorTest`, `ListPageTest`, `MultipartUploadTest`,
  `MultipartPartTest` -- conditional, pagination, and multipart value contracts.
- `MaterializationRequestTest`, `MaterializationAdmissionTest`, `MaterializationLeaseTest`,
  `MaterializationLeaseManagerTest`, `MaterializationLeaseExceptionTest` -- region/TTL policy,
  capability rotation/generation fencing, opaque-reference boundary, redaction, sanitized failure
  classes, and cleanup on success/failure/deadline/cancellation without masking the original error.
- `ObjectStoreClientFactoryTest` -- exact provider dispatch, tenant/reference propagation,
  independent acquisition, and fail-closed incomplete/null leaf registration.
- `ObjectStoreExceptionTest` -- hierarchy and message-content checks.
- `ObjectStoreAccessorContractTest` -- the shared behavioral suite (round-trip, ranged read,
  conditional write, paginated list, multipart completion/abort/cancellation/backpressure,
  provider-failure cleanup, abort drain, late-success and completion races, part bounds,
  concurrent conditional-write races, idempotent delete, missing-key failure, and overwrite).
- `ObjectStoreLeafConformanceTest` -- the reusable focused live-provider suite bound by the S3,
  GCS, and Azure Blob integration tests.
- `ObjectStoreAccessorCompatibilityTest` -- compile-time control proving a legacy implementor
  remains source-compatible, plus the conditional-put, pagination, and multipart compatibility
  adapters.
- `InMemoryObjectStoreAccessorTest` -- extends the contract suite, plus state-isolation,
  out-of-range, active-session/expiry, part-byte, and session-byte bounds specific to the fake.

## See also

- `appbase-client-cloud-core` -- the shared credential/factory/identity/retry/error/naming
  conventions this module builds on.
- `docs/planning/2.0.0/architecture/02-cloud.md` §2.1 -- the approved architecture this module
  implements.
