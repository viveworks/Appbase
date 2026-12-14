# appbase-ai-core-cloud

The Cloud-to-AI boundary (Plan P01-E03/#3071 N01): the one place an AI leaf (Bedrock, Vertex AI,
Azure OpenAI, and so on for N02-N04) acquires a tenant-scoped Cloud client, bounds a call with a
deadline, and translates a raw `CloudClientException` into a secret-safe `ChatProviderException`
-- so no leaf ever constructs a provider SDK client, credential chain, or retry loop directly.

> ## This module has no provider SDK dependency, and never will.
>
> No AWS/GCP/Azure SDK type appears anywhere here, and `CloudBoundaryDependencyConventionTest`
> enforces it today, before any leaf exists: it scans every `.java` file under `appbase-ai` for a
> fixed list of forbidden imports (provider credential chains, raw HTTP-client builders, and the
> two retry libraries this codebase has never used) and fails the moment a future leaf imports one
> directly instead of going through the types below.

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

Inside the leaf, any failure acquiring or calling the client is caught and translated before it
ever reaches a caller:

```java
Mono<ChatResponse> complete(ChatRequest request) {
    return Mono.defer(() -> {
        try {
            MyProviderClient client = scope.acquireClient();
            return deadline.apply(client.complete(request));
        } catch (CloudClientException e) {
            return Mono.error(CloudToAiFailureTranslator.toProviderException(
                    "my-provider", ChatErrorCode.PROVIDER_UNAVAILABLE, classify(e)));
        }
    });
}
```

`CloudToAiFailureTranslator.toProviderException` builds a `ChatProviderException`
(`appbase-ai-core`, #3069) from only a provider name, an error code, and a retry classification
-- `ChatProviderException`'s constructor structurally cannot accept a cause, so there is no
cause-chain path by which a secret embedded in the original `CloudClientException`'s message
(a credential reference, an endpoint, a raw SDK exception message) could reach the caller.
`AiCloudBoundaryContractTest<T>`, the shared test kit below, proves this for a planted secret by
walking the full exception chain, not just the outermost message.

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
}
```

It asserts a client-acquisition failure surfaces as a `ChatProviderException` with no planted
secret anywhere in the cause chain. `LeakyFixtureChatModelMutationTest` proves the assertion
itself actually fails against a deliberately non-compliant model (one that lets the raw
`CloudClientException` propagate uncaught) -- not just that it passes against a correct one.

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
