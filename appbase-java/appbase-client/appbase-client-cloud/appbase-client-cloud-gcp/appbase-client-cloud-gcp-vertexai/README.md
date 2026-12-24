# appbase-client-cloud-gcp-vertexai

GCP Vertex AI (Gemini) provider leaf for Plan P01-E03 (Appbase Multi-cloud AI Model Serving, N03,
navaneeth-mysore/Appbase#3352): `VertexAiChatModel` implements `ChatModel` over the Google Gen AI
SDK's `generateContent`/`generateContentStream` API. Composed around the N01 Cloud-to-AI boundary
(`appbase-ai-core-cloud`): never discovers credentials, constructs a raw Vertex AI client, or
implements its own retry loop.

## Why this module lives here, not under `appbase-ai`

Every other N02-N04-style AI leaf for a Cloud provider lives beside this one, under
`appbase-client-cloud-<provider>`, not under the `appbase-ai` reactor. `appbase-ai-core-cloud`'s
own `CloudBoundaryDependencyConventionTest` forbids a `com.google.genai.` source reference, or a
`com.google.genai` Maven dependency, anywhere under `appbase-ai` — and a real Vertex AI leaf
cannot avoid referencing the Google Gen AI SDK's own types directly to call it.

## SDK choice: `com.google.genai:google-genai`, not `com.google.cloud:google-cloud-vertexai`

`com.google.cloud:google-cloud-vertexai`'s own generative-AI module was deprecated by Google on
2025-06-24 with a shutdown date of 2026-06-24 — already past at the time this leaf was written.
`com.google.genai:google-genai` is Google's current, recommended unified client for the Gemini
Developer API and Vertex AI (this SDK's own javadoc also calls the Vertex AI path the "Gemini
Enterprise API" — same backend, renamed terminology in this SDK version; `Client.Builder.vertexAI(boolean)`
is a documented alias for `Client.Builder.enterprise(boolean)`).

## Why this leaf injects its own `VertexAiGenerativeClient`, not the SDK's own `Client`

AWS Bedrock's leaf injects `BedrockRuntimeAsyncClient` — the literal top-level AWS SDK type —
because that type is an interface, directly fakeable by a hand-written test double. The Google
Gen AI SDK's top-level `com.google.genai.Client` is a `final` concrete class whose `models`/
`async` members are plain fields populated by its own constructor, not overridable methods, so a
hand-written fake cannot substitute for it the same way. `VertexAiGenerativeClient` is this
leaf's own minimal interface, mirroring `com.google.genai.AsyncModels`'s two call signatures
exactly — the boundary this leaf depends on is unchanged ("an injected factory builds the real
client, this leaf never does"), only the shape of the injected type `T` differs from Bedrock's,
for the structural reason above.

## Scope and disclosed simplifications

- **Chat** maps `generateContent`/`generateContentStream` only.
- Gemini's safety ratings (`Candidate.safetyRatings()`, per-category probability/severity) are
  **not** surfaced in response/chunk metadata this increment — only folded into the neutral
  `FinishReason.CONTENT_FILTER` mapping when a safety-related finish reason
  (`SAFETY`/`RECITATION`/`PROHIBITED_CONTENT`/`BLOCKLIST`/`SPII`/`MODEL_ARMOR`/
  `IMAGE_SAFETY`/`IMAGE_PROHIBITED_CONTENT`/`IMAGE_RECITATION`) is reported. Widening to carry
  structured safety detail is a follow-on increment.
- **Retry classification** (`VertexAiRetryClassifier`) classifies `com.google.genai.errors.ApiException`
  by `code()` (HTTP-equivalent status) the same way `BedrockRetryClassifier` classifies
  `AwsServiceException` by HTTP status — the SDK's own javadoc does not explicitly state
  `code()` equals the HTTP status, but every surrounding description and the absence of any
  documented alternative accessor point to exactly that. `GenAiIOException` (this SDK's separate
  IO-layer failure type, which does not extend `java.io.IOException`) is classified as a
  retryable-transient failure explicitly, since the shared neutral baseline's own IOException
  detection does not reach it.
- **Credentials and client construction are out of scope for this leaf by design.** The model
  takes an externally constructed `AiCloudClientScope<VertexAiGenerativeClient>` — built from a
  `CloudClientFactory<VertexAiGenerativeClient>` and a `CloudCredentialReference` supplied by the
  caller (`appbase-client-cloud-core`). A production GCP credential-resolving factory is not
  shipped by this increment, matching the Bedrock leaf's own disclosed scope limit for AWS; the
  tests use `NeutralCloudClientFactory` wrapping an in-memory test double.
- **`stream()`'s successful content-delta iteration path** is reviewed and compiled this
  increment, but not exercised by an executed test. `com.google.genai.ResponseStream`'s
  constructor is undocumented by the SDK's published javadoc (no confirmed public/accessible
  constructor), so a hand-built fixture instance cannot safely be constructed without the
  ability to compile locally first (this engagement runs under a standing no-local-heavy-build
  policy) — simulating the real iteration behavior was judged too risky to guess at blind, the
  same judgment call the Bedrock leaf made for its own event-stream dispatch path.
  `stream()`'s synchronous-acquisition-failure mapping and pre-iteration cancellation (cancelling
  while the stream handle's future is still pending, before any `ResponseStream` is obtained) do
  not depend on constructing that type and are covered by `VertexAiChatModelTest`.
- `com.google.genai.ResponseStream#close()`'s precise effect on an in-flight HTTP call (hard
  abort vs. soft stop) is not described by the SDK's published javadoc; this leaf treats it as
  the SDK's one documented cancellation hook and wires it via `Flux`'s own `onDispose`, which
  guarantees it runs exactly once on every termination path (success, failure, or downstream
  cancellation).

## Model/capability matrix

| Model id | Chat (`complete`/`stream`) |
| --- | --- |
| Any Gemini model id accepted by `generateContent`/`generateContentStream` (e.g. `gemini-2.5-flash`) | ✅ complete, stream, system messages |

No embedding capability this increment (unlike the Bedrock leaf, which also implements
`EmbeddingModel`).

## Dependency and configuration

```xml
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-client-cloud-gcp-vertexai</artifactId>
    <version>${appbase.version}</version>
</dependency>
```

The model takes an externally constructed `AiCloudClientScope<VertexAiGenerativeClient>` — this
leaf never discovers GCP credentials or builds a Gen AI SDK `Client` itself:

```java
AiCloudClientScope<VertexAiGenerativeClient> scope = new AiCloudClientScope<>(
        myCloudClientFactory,                                    // your own CloudClientFactory<VertexAiGenerativeClient>
        new CloudCredentialReference(CloudProvider.GCP, tenantId, "vertexai-default"));

ChatModel vertexAi = new VertexAiChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(30)),
        new VertexAiRetryClassifier(), "gemini-2.5-flash", 500);
```

## Governed usage example

`GovernedChatModel` (`appbase-ai-core`) composes over any `ChatModel`, including this leaf,
with zero leaf-specific code — request/response redaction and content-free telemetry are
enforced identically regardless of provider:

```java
ChatModel governed = new GovernedChatModel(vertexAi, new DefaultChatRedactor(), ChatTelemetry.NOOP);
governed.complete(request).subscribe(response -> ...);
```

## Failure and cancellation semantics

This model translates every acquisition and call failure — synchronous or asynchronous — into a
secret-safe `ChatProviderException` (never chains the underlying cause), and the configured
`AiCloudCallDeadline` actually bounds and cancels a hanging call for both `complete()` and
`stream()`. `VertexAiChatModelContractTest` (N05) proves this formally against the shared
`AiCloudBoundaryContractTest` kit, the same contract every Cloud leaf in this epic now proves.

## Tests

`VertexAiChatModelTest` is this leaf's own fixture-based suite, built on
`FakeVertexAiGenerativeClient` (a hand-written `VertexAiGenerativeClient` test double exercising
exactly the two operations this leaf calls). It deliberately does not reuse the shared
`ProviderLeafConformance` kit from `appbase-ai-core`, for the same reason `BedrockChatModelTest`
does not: this leaf's retry classifier does not extract a specific retry-after delay the shared
kit's throttled fixture asserts. `VertexAiChatModelContractTest` additionally proves the shared
Cloud boundary contract (N05).

Run this leaf's own tests from the repository root:

```sh
mvn -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-gcp/appbase-client-cloud-gcp-vertexai -am test
```
