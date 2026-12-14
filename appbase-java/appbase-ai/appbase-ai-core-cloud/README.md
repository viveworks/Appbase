# appbase-ai-core-cloud

The Cloud-to-AI boundary (Plan P01-E03/#3071 N01): the one place an AI leaf (Bedrock, Vertex AI,
Azure OpenAI, and so on for N02-N04) acquires a tenant-scoped Cloud client, bounds a call with a
deadline, and translates a raw `CloudClientException` into a secret-safe `ChatProviderException`
-- so no leaf ever constructs a provider SDK client, credential chain, or retry loop directly.

> ## This module has no provider SDK dependency, and never will.
>
> No AWS/GCP/Azure SDK type appears anywhere here, and `CloudBoundaryDependencyConventionTest`
> enforces it today, before any leaf exists: it scans every `.java` file under `appbase-ai` for a
> fixed list of forbidden source references (provider credential chains, raw HTTP-client
> builders, raw service-client namespaces, and the two retry libraries this codebase has never
> used) -- anywhere in the file, not just on an import line, since a fully qualified call with no
> import bypasses an import-line-only scan -- and every `pom.xml` under `appbase-ai` for a
> forbidden dependency `groupId`, rejecting a property-indirected `groupId` outright since this
> reactor requires literal coordinates so the scan can actually check them, so a leaf can bypass
> neither the source scan nor the dependency scan to construct a raw SDK/HTTP client directly
> instead of going through the types below. The self-exclusion the detector file needs to
> legitimately document these prefixes as text is scoped to exactly that one file, not its whole
> package.

## The boundary

| Shared concept | Type | What it is not |
|---|---|---|
| Acquires a tenant-scoped client for one call | `AiCloudClientScope<T>` | Not a cache -- `acquireClient()` delegates fresh to the factory every call, never reuses an instance across calls |
| Bounds a call's duration and cancels on expiry | `AiCloudCallDeadline` | Not a retry mechanism -- bounds exactly one call |
| Translates a Cloud failure into an AI-neutral one | `CloudToAiFailureTranslator` | Not a place that re-wraps or logs the cause -- the translated exception carries no cause at all |

## A leaf never sees `CloudClientException`, and never leaks a secret trying to translate it

A leaf's `ChatModel` implementation acquires its client through an injected
`AiCloudClientScope<T>`, built from the Cloud layer's own `CloudClientFactory<T>` and
`CloudCredentialReference` (`appbase-client-cloud-core`, #3072) -- this module adds no new
credential or client-construction mechanism of its own:

```java
ChatModel model = new MyProviderChatModel(
        new AiCloudClientScope<>(myCloudClientFactory, myCredentialReference));
```

Inside the leaf, every failure acquiring OR calling the client is translated before it ever
reaches a caller -- `CloudToAiFailureTranslator.translating` is the one mandatory composition a
leaf wraps its whole call in, not a `try/catch` around only the synchronous acquisition call. A
`try/catch` there misses a Cloud-layer failure the provider's own publisher signals later,
asynchronously or mid-stream (an actual gap round-1 review of this module caught):

```java
Mono<ChatResponse> complete(ChatRequest request) {
    Mono<MyResponse> call = deadline.apply(Mono.defer(() -> scope.acquireClient().complete(request)));
    return CloudToAiFailureTranslator.translating(
                    call, "my-provider", ChatErrorCode.PROVIDER_UNAVAILABLE, this::classify)
            .map(this::toChatResponse);
}
```

`Mono.defer` converts a synchronous throw from `scope.acquireClient()` into the same `onError`
channel `translating`'s `onErrorMap` already covers, so one composition handles both the
synchronous acquisition failure and an asynchronous/mid-stream one from `client.complete(...)`
itself -- the same shape applies to `stream()` with `Flux.defer`/`Flux`.

`CloudToAiFailureTranslator.translating` (and the lower-level `toProviderException` it calls)
builds a `ChatProviderException` (`appbase-ai-core`, #3069) from only a provider name, an error
code, and a retry classification -- `ChatProviderException`'s constructor structurally cannot
accept a cause, so there is no cause-chain path by which a secret embedded in the original
`CloudClientException`'s message (a credential reference, an endpoint, a raw SDK exception
message) could reach the caller. `AiCloudBoundaryContractTest<T>`, the shared test kit below,
proves this for a planted secret -- for both the synchronous-acquisition and the
asynchronous/mid-stream failure path, and for both `complete()` and `stream()` -- by walking the
full exception chain, not just the outermost message.

## Deadline and cancellation are one mechanism, not two

`AiCloudCallDeadline.apply` is a thin wrapper over `Mono#timeout(Duration)` /
`Flux#timeout(Duration)`: Reactor's own timeout operator both bounds the call's duration and
cancels the upstream subscription on expiry, so a leaf's `stream()` call is cancelled at the
provider SDK level (the underlying event-stream subscription), not just abandoned locally.
Retry is deliberately out of scope here -- across-call retry is
`CloudRetrySpecs.backoffWithClassification` (`appbase-client-cloud-core`)'s job, composed around
this deadline by the leaf, not inside it. This module only maps a `CloudRetryClassification` to
an AI-side `RetryDirective` via `CloudToAiFailureTranslator.toRetryDirective`.

## Shared contract test kit

`AiCloudBoundaryContractTest<T>` (published via this module's test-jar, the same mechanism
`CloudClientFactoryContractTest` uses in `appbase-client-cloud-core`) is the one shared suite
every leaf's `ChatModel` runs once N02-N04 land:

```java
class MyProviderChatModelContractTest extends AiCloudBoundaryContractTest<MyProviderClient> {
    protected CloudCredentialReference reference() { return myReference; }
    protected ChatModel modelFor(AiCloudClientScope<MyProviderClient> scope) {
        return new MyProviderChatModel(scope);
    }
    protected ChatRequest sampleRequest() { return myRequest; }
    protected AiCloudCallDeadline deadline() { return myDeadline; }
    public ChatModel modelOverAnAsynchronouslyFailingCall() { ... }
    protected HangingCallProbe hangingCallProbe() { ... }
}
```

For both `complete()` and `stream()`, asserted independently (a leaf implements the two call
styles separately, so a leaf can bound or translate one and not the other and must still fail
if so), it asserts: a client-acquisition failure surfaces as a `ChatProviderException` with no
planted secret anywhere in the cause chain, AND the injected factory was actually invoked (an
observable counter, not just the outcome -- a leaf that ignores `scope` and fabricates its own
exception cannot pass by accident); an asynchronous/mid-stream call failure is translated the
same way; and the call never completes is bounded by the leaf's own `AiCloudCallDeadline` and
actually cancels the underlying call -- `complete()` and `stream()` each get their own
hanging-probe assertion, so a leaf that deadlines one and forgets the other still fails.
`LeakyFixtureChatModelMutationTest` proves these assertions actually fail against deliberately
non-compliant models (one that lets the raw `CloudClientException` propagate uncaught on both
the synchronous-acquisition and the asynchronous-call path; another that deadlines `complete()`
but omits the deadline from `stream()`) -- not just that they pass against a correct one.

## Configuration

This module has none of its own -- no provider SDK client, no credential resolution. A leaf's
own `AiCloudCallDeadline` timeout value and whatever provider-specific configuration it needs are
unaffected by anything here.

## Tests, stacktest, and Docker

```shell
mvn test -pl appbase-java/appbase-ai/appbase-ai-core-cloud
```

Every test here is a fast, in-process unit test (JUnit5 + `reactor-test`'s
`StepVerifier.withVirtualTime` for the deadline tests) -- no Docker, no emulator, nothing gated.
`appbase-stacktest` does not apply to this module: there is no leaf, network call, or external
service here to integration-test; that proof belongs to N02-N04's own leaf modules once they
exist.

## See also

- [`appbase-client-cloud-core`](../../appbase-client/appbase-client-cloud/appbase-client-cloud-core)
  -- the Cloud-side types this module consumes (`CloudClientFactory`, `CloudCredentialReference`,
  `CloudRetryClassification`, `CloudRetrySpecs`); this module adds no new credential or client
  mechanism of its own.
- [`appbase-ai-core`](../appbase-ai-core) -- `ChatModel`, `ChatProviderException`,
  `RetryDirective`, and the rest of the AI-side types this module's translator builds.
