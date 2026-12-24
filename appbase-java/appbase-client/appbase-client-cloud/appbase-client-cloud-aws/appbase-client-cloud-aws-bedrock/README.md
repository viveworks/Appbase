# appbase-client-cloud-aws-bedrock

AWS Bedrock provider leaf for Plan P01-E03 (Appbase Multi-cloud AI Model Serving, N02,
navaneeth-mysore/Appbase#3350): `BedrockChatModel` implements `ChatModel` over the Bedrock
Runtime `Converse`/`ConverseStream` API, and `BedrockEmbeddingModel` implements `EmbeddingModel`
over Amazon Titan Text Embeddings' `InvokeModel` API. Both are composed around the N01
Cloud-to-AI boundary (`appbase-ai-core-cloud`): neither discovers credentials, constructs a raw
Bedrock client, or implements its own retry loop.

## Why this module lives here, not under `appbase-ai`

Every other N02-N04-style AI leaf for a Cloud provider is expected to live beside this one, under
`appbase-client-cloud-<provider>`, not under the `appbase-ai` reactor. `appbase-ai-core-cloud`'s
own `CloudBoundaryDependencyConventionTest` forbids a `software.amazon.awssdk.services.*` source
reference, or a `software.amazon.awssdk` Maven dependency, anywhere under `appbase-ai` — and a
real Bedrock leaf cannot avoid referencing `BedrockRuntimeAsyncClient`, `ConverseRequest`, and
friends directly to call them. `appbase-ai-openai`/`appbase-ai-anthropic` are unaffected by that
gate because OpenAI and Anthropic are not Cloud providers; Bedrock, Vertex AI, and Azure OpenAI
are, so their leaves belong in the Client-Cloud tree where a provider SDK dependency is already
normal (as `appbase-client-cloud-aws-s3` shows for S3).

## Scope and disclosed simplifications

- **Chat** maps `Converse`/`ConverseStream` only — not the older per-model `InvokeModel` JSON
  chat path. AWS's own guidance frames Converse as the consistent cross-model surface going
  forward, and that is the one surface this leaf owns.
- **Embedding** recognizes only the Amazon Titan Text Embeddings family (a model id containing
  `titan-embed`). A leaf bound to any other model id — Cohere Embed, for example, which uses a
  different request/response body — fails every `embed()` call immediately with
  `EmbeddingErrorCode.UNSUPPORTED_CAPABILITY`, without attempting a doomed wire call. This is the
  Plan's own prescribed handling for "a selected model without embedding support," not a
  placeholder; widening to other embedding-capable families is a follow-on increment.
- Titan's own `InvokeModel` body accepts exactly one `inputText` per call — there is no native
  batch endpoint — so a batch `EmbeddingRequest` issues one bounded-concurrency call per input
  and reassembles the results in the request's original order.
- **Retry classification** (`BedrockRetryClassifier`) only distinguishes HTTP 429 (throttled) and
  5xx (transient) from everything else; there is no documented Bedrock-specific retry-after value
  to extract, so a throttled failure always reports a retryable delay as *unknown* rather than
  guessing at an unconfirmed header or response field.
- **Credentials and client construction are out of scope for this leaf by design.** Both models
  take an externally constructed `AiCloudClientScope<BedrockRuntimeAsyncClient>` — built from a
  `CloudClientFactory<BedrockRuntimeAsyncClient>` and a `CloudCredentialReference` supplied by the
  caller (`appbase-client-cloud-core`). A production AWS credential-resolving factory is not
  shipped by this increment; the tests use `NeutralCloudClientFactory` wrapping an in-memory test
  double.
- **`stream()`'s successful content-delta dispatch path** — the
  `ConverseStreamResponseHandler.Visitor` wiring inside `BedrockChatModel` — is reviewed and
  compiled this increment, but not exercised by an executed test. Simulating the AWS SDK's own
  internal event-stream-to-visitor dispatch from a hand-built test double, without the ability to
  compile locally first (this engagement runs under a standing no-local-heavy-build policy), was
  judged too risky to guess at blind. `stream()`'s failure-mapping and cancellation paths, which
  do not depend on that dispatch machinery, are covered by `BedrockChatModelTest`. A follow-up
  increment should add real coverage of the success path once hosted CI confirms the wiring
  compiles.

## Model/capability matrix

| Model id | Chat (`complete`/`stream`) | Embedding (`embed`) |
| --- | --- | --- |
| Any Converse-compatible model id (e.g. `amazon.nova-lite-v1:0`) | ✅ complete, stream, system messages | — (not routed here) |
| A model id containing `titan-embed` (Amazon Titan Text Embeddings) | — (not routed here) | ✅ vector embedding, bounded-concurrency batch |
| Any other model id | — | ❌ fails fast with `EmbeddingErrorCode.UNSUPPORTED_CAPABILITY`, no wire call attempted |

## Dependency and configuration

```xml
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-client-cloud-aws-bedrock</artifactId>
    <version>${appbase.version}</version>
</dependency>
```

Both models take an externally constructed `AiCloudClientScope<BedrockRuntimeAsyncClient>` — this
leaf never discovers AWS credentials or builds a `BedrockRuntimeAsyncClient` itself:

```java
AiCloudClientScope<BedrockRuntimeAsyncClient> scope = new AiCloudClientScope<>(
        myCloudClientFactory,                                    // your own CloudClientFactory<BedrockRuntimeAsyncClient>
        new CloudCredentialReference(CloudProvider.AWS, tenantId, "bedrock-default"));

ChatModel bedrock = new BedrockChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(30)),
        new BedrockRetryClassifier(), "amazon.nova-lite-v1:0", 500);

EmbeddingModel bedrockEmbeddings = new BedrockEmbeddingModel(scope,
        AiCloudCallDeadline.of(Duration.ofSeconds(30)), new BedrockRetryClassifier(),
        "amazon.titan-embed-text-v2:0", 8);
```

## Governed usage example

`GovernedChatModel` (`appbase-ai-core`) composes over any `ChatModel`, including this leaf,
with zero leaf-specific code — request/response redaction and content-free telemetry are
enforced identically regardless of provider:

```java
ChatModel governed = new GovernedChatModel(bedrock, new DefaultChatRedactor(), ChatTelemetry.NOOP);
governed.complete(request).subscribe(response -> ...);
```

## Failure and cancellation semantics

Both models translate every acquisition and call failure — synchronous or asynchronous — into a
secret-safe `ChatProviderException` (never chains the underlying cause), and the configured
`AiCloudCallDeadline` actually bounds and cancels a hanging call for both `complete()`/`embed()`
and `stream()`. `BedrockChatModelContractTest` (N05) proves this formally against the shared
`AiCloudBoundaryContractTest` kit, the same contract every Cloud leaf in this epic now proves.

## Tests

`BedrockChatModelTest` and `BedrockEmbeddingModelTest` are this leaf's own fixture-based suites,
built on `FakeBedrockRuntimeAsyncClient` (a hand-written `BedrockRuntimeAsyncClient` test double
exercising exactly the three operations this leaf calls). They deliberately do not reuse the
shared `ProviderLeafConformance` kit from `appbase-ai-core`: that kit's throttled fixture asserts
a specific 3-second retry-after delay this leaf does not extract (see above), so reusing it here
would require fabricating behavior this leaf does not actually implement.
`BedrockChatModelContractTest` additionally proves the shared Cloud boundary contract (N05).

Run this leaf's own tests from the repository root:

```sh
mvn -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-aws/appbase-client-cloud-aws-bedrock -am test
```
