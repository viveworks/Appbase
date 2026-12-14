# appbase-client-cloud-core

Provider-neutral shared conventions for every `appbase-client-cloud-*` SPI leaf (architecture doc
`docs/planning/2.0.0/architecture/02-cloud.md` §2.1): tenant-scoped credential references,
injected client factories, provider identity precedence, retry classification, sanitized cloud
exceptions, cross-leaf naming for health/metrics/tracing, and a neutral contract test kit.

> ## This module has no provider SDK dependency, and never will.
>
> No AWS/GCP/Azure SDK type appears anywhere here. A leaf (`appbase-client-cloud-storage-
> objectstore-s3`, and so on for N02-N06) depends on this module; this module never depends on a
> leaf. That is what makes "no mega `CloudProvider` abstraction" (§2.1's own rule) enforceable
> rather than aspirational -- there is no shared base class a leaf could smuggle provider-specific
> behavior into that every other provider would then inherit.

## The client model

| Shared concept | Type | What it is not |
|---|---|---|
| Tenant-scoped credential pointer | `CloudCredentialReference` | Not the credential itself -- opaque, never secret-bearing |
| Resolved credential material | `CloudCredential<C>` | Not `Comparable`, not a client key, never accepted by `CloudClientFactory`/`CloudClientException` |
| Builds a client for one reference | `CloudClientFactory<T>` | Not `AppbaseFactory<T>` (that is zero-argument/singleton-shaped) |
| Resolves a reference by configuration precedence | `CloudCredentialReferenceResolver` + `CloudIdentityPrecedence` | Not something each leaf re-derives |
| Classifies a failure for retry | `CloudRetryClassifier` / `DefaultCloudRetryClassifier` | Not a leaf's own `retryWhen` loop |
| Builds the actual retry spec | `CloudRetrySpecs.backoffWithClassification` | Not a replacement for `AbstractReactiveAccessor`'s timeout/metrics/tracing/backpressure spine |
| Sanitized failure | `CloudClientException` | Not `AppbaseClientException` (checked) -- unchecked, reactive-error-channel shaped |
| Collision-free label for health/metrics/tracing | `CloudClientNames.label` | Not something a leaf hand-concatenates |

## Credentials never cross this module's boundary as raw values

`CloudCredentialReference` holds exactly three non-secret fields (provider, tenant id, an opaque
reference id) -- there is no field here shaped to hold a secret, so there is nothing for
`toString()`, a log line, or a metric/trace tag built from a reference to leak. The actual secret
material only exists wrapped in `CloudCredential<C>`, which is deliberately **not**
`Comparable`, not a client key, and not accepted anywhere in `CloudClientFactory` or
`CloudClientException`'s public signatures --
`CloudClientExceptionTest#neitherCloudClientExceptionNorCloudClientFactoryEverAcceptsARawCloudCredentialParameter`
proves this by reflection, so a future edit that tries to "simplify" by accepting a resolved
credential directly fails that test at the edit, not later when something actually leaks.

```java
CloudCredentialReference ref = new CloudCredentialReference(CloudProvider.AWS, "tenant-42", "secretsmanager-prod-s3-writer");

// A leaf's own CloudCredentialResolver<AwsCredentialsProvider> turns this into the real thing --
// appbase-client-cloud-core itself ships no provider-backed resolver, only the neutral fake:
CloudCredentialResolver<String> resolver = new InMemoryCloudCredentialResolver<String>()
        .register(ref, "fake-value-for-tests-only");
CloudCredential<String> resolved = resolver.resolve(ref);
```

## Retry classification composes with, not replaces, the existing reactive spine

Every other Appbase reactive client module (including the current `appbase-client-cloud-aws-s3`
leaf) gets deadlines/cancellation/metrics/tracing/backpressure from
`AbstractReactiveAccessor`/`ReactiveOperationConfiguration` -- that spine's own retry has no
concept of "this failure can never succeed no matter how many times it is retried." A leaf wires
classification in *underneath* that spine, not instead of it:

```java
protected <T> Mono<T> myOperation(String op, Supplier<Mono<T>> driverCall) {
    // classification-aware retry runs first (inner); the inherited mono(op, ...) spine's own
    // timeout/metrics/tracing/backpressure still wraps around it (outer) -- set
    // ReactiveOperationConfiguration.isRetryEnabled() = false so retry does not run twice.
    return mono(op, () -> driverCall.get().retryWhen(
            CloudRetrySpecs.backoffWithClassification(myProviderClassifier, 3,
                    Duration.ofMillis(100), Duration.ofSeconds(2), 0.5)));
}
```

`myProviderClassifier` extends `DefaultCloudRetryClassifier` and overrides
`classifyKnownShapes` with provider-specific knowledge (e.g. an AWS throttling exception type) --
it never builds its own backoff loop (the "leaf-owned retry stacks" the N01 AC prohibits).

## Health/telemetry: this module defines naming, not the checker itself

A leaf's `HealthChecker` (e.g. a future `ObjectStoreHealthChecker`) follows the exact existing
shape `S3HealthChecker`/`ZooKeeperHealthChecker`/`FirebaseAppHealthChecker` already use in
`appbase-service-core`, registered there -- **not** in this module, which deliberately has no
dependency on `appbase-service-core` (client modules depend on services there today, never the
reverse; this module does not invert that). What N01 adds that did not exist before tenant
scoping: `CloudClientNames.label(reference, concern)`, a deterministic, collision-free label
(`provider:tenantId:referenceId:concern`) so two different tenants' health checks, metrics, and
tracing spans never silently merge under one name the way a singleton-keyed checker like
`S3HealthChecker` (`S3ClientsService.class.getName()`, one key for the whole JVM) would if reused
naively across tenants. Metrics/tracing themselves still come from
`AbstractReactiveAccessor`'s inherited Timer/Span -- extend it, do not bring a separate
`MeterRegistry`/`Tracer`.

## Neutral test kit

`CloudClientFactoryContractTest<T>` (published via this module's `tests` classifier, same
mechanism `appbase-client-core` uses for its own shared test helpers) is the one shared suite a
concern's neutral fake and its real AWS/GCP/Azure leaves all run, per the Plan ("each concern
starts with a neutral fake and shared contract, then AWS, GCP and Azure run the identical
behavioral suite"):

```java
class MyObjectStoreFakeFactoryTest extends CloudClientFactoryContractTest<MyObjectStoreClient> {
    protected CloudClientFactory<MyObjectStoreClient> factory() { return myNeutralFactory; }
    protected CloudCredentialReference referenceA() { return ...; }
    protected CloudCredentialReference referenceB() { return ...; }
}
```

It asserts non-null construction, per-reference client independence (catches the "mutable
SDK-client leakage" AC concern directly -- `NeutralCloudClientFactoryTest#leakingFactoryFailsTheIndependenceCheck`
proves the check actually fails on a deliberately-leaking factory, not just that it passes on a
correct one), and fail-closed behavior on a null reference.

## Configuration

This module has none of its own -- it has no provider SDK client to configure. A leaf's own
`ReactiveOperationConfiguration` (timeout/retry/scheduler/metrics/tracing) and whatever
provider-specific configuration it needs are unaffected by anything here.

## Tests

```shell
mvn test -pl appbase-client/appbase-client-cloud/appbase-client-cloud-core
```

Every test here is a fast, in-process unit test (JUnit5 + `reactor-test`'s `StepVerifier` for the
retry-spec tests) -- no Docker, no emulator, nothing gated, since this module has no external
dependency to gate against.

## See also

- [`appbase-client-cloud-aws-s3`](../appbase-client-cloud-aws/appbase-client-cloud-aws-s3) --
  the one SPI leaf that exists today; N02 (object-store SPI) adapts it onto the shared
  conventions here, it is not being replaced by them.
- `docs/planning/2.0.0/architecture/02-cloud.md` §2.1 -- the architecture this module implements
  the shared half of.
