# Appbase Client Cloud Storage Object Store

Provider-neutral object-store SPI (architecture doc §2.1, P02-E01-T02): one accessor contract
that an S3, GCS or Azure Blob leaf each implement identically, so swapping a deployment's
object-store leaf is a dependency/config change, never a caller-code change.

## What this module provides

| Concern | Type |
|---|---|
| Object metadata (as returned by `list`) | `Blob` |
| An inclusive byte range for a ranged `get` | `ByteRange` |
| The accessor contract every leaf implements | `ObjectStoreAccessor` |
| Sanitized failure type | `ObjectStoreException` (extends `appbase-client-cloud-core`'s `CloudClientException`) |
| The neutral fake every leaf's own test also runs against | `InMemoryObjectStoreAccessor` |
| The shared behavioral suite every leaf's test extends | `ObjectStoreAccessorContractTest` (published as this module's `tests` classifier) |

## What this module is not

- **Not a provider SDK dependency.** This module has zero AWS/GCP/Azure SDK classes on its
  classpath -- `appbase-client-cloud-aws-s3` (an existing module) and the GCS/Azure leaves this
  epic still owes depend on this module and on `appbase-client-cloud-core`, never the reverse.
- **Not the whole of T02's scope.** Conditional/versioned put, pagination cursors, multipart
  upload, and the AWS/GCP/Azure leaf adaptations are named in T02's scope but not part of this
  module -- this increment's five operations (`put`, `get`, ranged `get`, `list`, `delete`) are
  each fully specified and fully tested, rather than a larger, half-finished surface rushed to
  completion. Per the PR #56 cap adjudication, this remaining scope is tracked as its own issue
  (navaneeth-mysore/Appbase#4085, a sub-issue of #3361) rather than owed on this PR.
- **Not a health checker.** `appbase-service-core`'s existing `S3HealthChecker` (and its GCS/Azure
  counterparts, once they exist) stay exactly where they are -- they already do active,
  provider-specific probes and depend on the relevant client module; this module, one layer
  below, never depends back up into `appbase-service-core`.

## Streaming shape

`put`'s `content` parameter is `Flux<ByteBuffer>` -- a backpressure-aware streaming upload
source, matching how every target provider's own async SDK accepts an upload body (S3
`AsyncRequestBody`, GCS's resumable upload stream, Azure Blob's Flux upload overloads).

`get`'s result is `Mono<InputStream>`, matching architecture doc §2.1's interface-shape table
exactly. This is the same "reactive handle onto a blocking resource" pattern
`AbstractReactiveAccessor.monoFromBlocking` already documents elsewhere in Appbase: obtaining the
stream (resolving the range/condition, opening the connection) is the part made reactive; the
`InputStream` itself, once obtained, is read synchronously like any other JDK stream.

```java
ObjectStoreAccessor accessor = objectStoreClientFactory.createClient(credentialReference);

accessor.put("upload-report", "reports/2026-12.csv", Flux.just(chunk1, chunk2))
        .then(accessor.get("fetch-report", "reports/2026-12.csv"))
        .map(this::readFully)
        .subscribe();
```

## Test kit

A leaf's own test extends the published contract instead of re-deriving it:

```java
class S3ObjectStoreAccessorTest extends ObjectStoreAccessorContractTest {
    @Override
    protected ObjectStoreAccessor accessor() {
        return new S3ObjectStoreAccessor(testS3Client());
    }
}
```

`InMemoryObjectStoreAccessor` both dogfoods this contract (`InMemoryObjectStoreAccessorTest`) and
is available for any other module's own tests that need an object store without a provider leaf
on the classpath.

## Stacktest / Docker applicability

None in this module. It has no provider SDK, no network calls, and no container dependency --
`InMemoryObjectStoreAccessor` is a plain in-memory `ConcurrentHashMap`. Stacktest/emulator
evidence belongs to the AWS/GCP/Azure leaf modules once they exist, against each leaf's own
provider emulator (e.g. S3-compatible `MinIO`/LocalStack for the AWS leaf).

## Configuration

None. This module has no Spring configuration of its own -- a leaf module wires its own accessor
bean using this module's types plus `appbase-client-cloud-core`'s `CloudClientFactory`/
`CloudCredentialReference`.

## Tests

- `BlobTest`, `ByteRangeTest` -- model-type validation and equality.
- `ObjectStoreExceptionTest` -- hierarchy and message-content checks.
- `ObjectStoreAccessorContractTest` -- the shared behavioral suite (round-trip, ranged read,
  prefix list, idempotent delete, missing-key failure, overwrite).
- `InMemoryObjectStoreAccessorTest` -- extends the contract suite, plus state-isolation and
  out-of-range checks specific to the fake.

## See also

- `appbase-client-cloud-core` -- the shared credential/factory/identity/retry/error/naming
  conventions this module builds on.
- `docs/planning/2.0.0/architecture/02-cloud.md` §2.1 -- the approved architecture this module
  implements.
