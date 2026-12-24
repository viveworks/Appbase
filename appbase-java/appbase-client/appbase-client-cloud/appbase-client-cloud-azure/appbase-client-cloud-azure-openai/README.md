# appbase-client-cloud-azure-openai

Azure OpenAI provider leaf for Plan P01-E03 (Appbase Multi-cloud AI Model Serving, N04,
navaneeth-mysore/Appbase#3355): `AzureOpenAiChatModel` implements `ChatModel` over the OpenAI
Java SDK's chat-completions API, pointed at an Azure OpenAI deployment's v1-compatible endpoint.
Composed around the N01 Cloud-to-AI boundary (`appbase-ai-core-cloud`): never discovers
credentials, constructs a raw provider client, or implements its own retry loop.

## Why this module lives here, not under `appbase-ai`

Every other N02-N04-style AI leaf for a Cloud provider lives beside this one, under
`appbase-client-cloud-<provider>`, not under the `appbase-ai` reactor, matching the established
Cloud-provider-leaf placement convention (parallel to the AWS Bedrock and GCP Vertex AI leaves).
A separate, unrelated `appbase-ai-openai` module already uses this same SDK directly under
`appbase-ai`, for the non-Cloud, direct-OpenAI-API provider — `com.openai` itself is not
forbidden under `appbase-ai`; this leaf's placement is purely about which Cloud provider it
targets, not a dependency restriction.

## SDK choice: `com.openai:openai-java`, not `com.azure:azure-ai-openai` or `com.azure:azure-ai-inference`

`com.azure:azure-ai-openai` (the prior dedicated Azure OpenAI Java SDK) states in its own GitHub
README that it "won't receive updates in its current form" and directs callers to the official
OpenAI Java library instead. The separate `com.azure:azure-ai-inference` SDK was formally
retired by Microsoft on 2026-08-26 — already past at the time this leaf was written. Microsoft's
current guidance for Java callers, including against Azure OpenAI's v1-compatible endpoint
(`https://<resource>.openai.azure.com/openai/v1/`), is the official, provider-neutral
`com.openai:openai-java` SDK — confirmed via live Maven Central metadata at the time of this
change. A production client built from this increment's injected factory is expected to point
that SDK's builder at the Azure v1-compatible endpoint rather than OpenAI's own API; constructing
that client is out of scope for this leaf (see below).

## Why this leaf injects its own `AzureOpenAiChatClient`, not the SDK's own `OpenAIClientAsync`

AWS Bedrock's leaf injects `BedrockRuntimeAsyncClient` — the literal top-level AWS SDK type —
because that type is an interface with only a handful of operations, directly fakeable by a
hand-written test double. The OpenAI Java SDK's top-level `com.openai.client.OpenAIClientAsync`
is also a plain interface, so it is technically fakeable the same way, unlike Vertex AI's `final`
`com.google.genai.Client` — but it declares 29 abstract accessors (one per unrelated API surface:
embeddings, images, audio, files, fine-tuning, batches, moderations, vector stores, and more)
with no default bodies, plus another 26 on its nested `WithRawResponse`, none of which this leaf
calls. `AzureOpenAiChatClient` is this leaf's own minimal interface, mirroring exactly the two
chat-completions operations this leaf uses — the boundary this leaf depends on is unchanged ("an
injected factory builds the real client, this leaf never does"), only the shape of the injected
type `T` differs from Bedrock's, to avoid ~53 throwaway override methods purely to satisfy an
interface whose other surface is irrelevant here.

## Scope and disclosed simplifications

- **Dependency coordinate: `com.openai:openai-java-core` directly, not the `com.openai:openai-java`
  aggregator, pinned to 5.12.1 locally rather than via the shared `openai-java.version` property.**
  `appbase-ai-openai` (a separate, unrelated direct-OpenAI leaf under `appbase-ai`) already
  manages that property at an older version, and pins the aggregator's transitive
  `openai-java-client-okhttp` to `test` scope for its own purposes; depending on the aggregator
  here inherited that scope through the transitive chain down to `openai-java-core`, demoting
  this leaf's own compile classpath. This leaf's code never references anything from
  `openai-java-client-okhttp` (no client-construction type), so depending on `openai-java-core`
  directly, at its own explicit version, avoids the collision entirely.
- **Chat** maps the chat-completions `create`/`createStreaming` operations only.
- Unlike Gemini's single combined `systemInstruction` field or Bedrock's dedicated system-message
  list, this SDK's chat-completions request has no singular system slot: every `ChatMessage` maps
  onto the ordered `messages` list in place, preserving the caller's own message ordering exactly
  (`SYSTEM`/`USER`/`ASSISTANT` each appended in list order via `addSystemMessage`/
  `addUserMessage`/the generic `addMessage(ofAssistant(...))` — this SDK has no
  `addAssistantMessage` convenience).
- The neutral `FinishReason` enum has no `TOOL_CALLS`-equivalent constant. This SDK's own
  `tool_calls` and (deprecated) `function_call` finish reasons map to `FinishReason.OTHER`, the
  same disclosed-scope-limitation pattern as any other finish reason this contract has no
  dedicated constant for.
- **Streaming usage is not reported.** This SDK only returns token usage for a streamed response
  on a separate, final, empty-`choices()` chunk when the request opts in via
  `stream_options.include_usage`; this increment does not set that option (its exact builder
  method was not independently source-verified this increment), so `stream()`'s terminal
  `ChatChunk` always reports `usage()` as empty — valid per `ChatChunk`'s own contract (usage is
  optional even on a terminal chunk) but a real limitation versus the non-streaming `complete()`
  path, which does require usage. Wiring `stream_options.include_usage` is a follow-on increment.
- **Retry classification** (`AzureOpenAiRetryClassifier`) classifies by
  `OpenAIServiceException.statusCode()`, an accessor on this SDK's own shared abstract exception
  base — simpler than Vertex AI's or Bedrock's classifiers, which must pattern-match concrete
  subclasses, since every HTTP-level failure in this SDK already exposes its status through one
  base type. `OpenAIIoException` (this SDK's separate IO-layer failure type, which does not
  extend `java.io.IOException`, the same shape as Vertex AI's `GenAiIOException`) is classified
  as a retryable-transient failure explicitly, since the shared neutral baseline's own
  IOException detection does not reach it.
- **Credentials and client construction are out of scope for this leaf by design.** The model
  takes an externally constructed `AiCloudClientScope<AzureOpenAiChatClient>` — built from a
  `CloudClientFactory<AzureOpenAiChatClient>` and a `CloudCredentialReference` supplied by the
  caller (`appbase-client-cloud-core`). A production Azure credential-resolving factory (API-key
  or Entra ID) is not shipped by this increment, matching the Bedrock and Vertex AI leaves' own
  disclosed scope limit; the tests use `NeutralCloudClientFactory` wrapping an in-memory test
  double. Microsoft's own documentation was observed to give two different OAuth scope strings
  for Entra ID token acquisition across different pages (`https://ai.azure.com/.default` and
  `https://cognitiveservices.azure.com/.default`); this is noted here, unresolved, since no
  production credential factory ships this increment to be affected by it.

## Model/capability matrix

| Model/deployment id | Chat (`complete`/`stream`) |
| --- | --- |
| Any Azure OpenAI chat-completions deployment id (e.g. `gpt-4o`) | ✅ complete, stream, system messages (streaming usage not reported — see above) |

No embedding capability this increment (unlike the Bedrock leaf, which also implements
`EmbeddingModel`).

## Dependency and configuration

```xml
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-client-cloud-azure-openai</artifactId>
    <version>${appbase.version}</version>
</dependency>
```

The model takes an externally constructed `AiCloudClientScope<AzureOpenAiChatClient>` — this
leaf never discovers Azure credentials or builds an OpenAI SDK client itself. A production
factory is expected to point the OpenAI SDK's own builder at the Azure OpenAI deployment's
v1-compatible endpoint (`https://<resource>.openai.azure.com/openai/v1/`):

```java
AiCloudClientScope<AzureOpenAiChatClient> scope = new AiCloudClientScope<>(
        myCloudClientFactory,                                    // your own CloudClientFactory<AzureOpenAiChatClient>
        new CloudCredentialReference(CloudProvider.AZURE, tenantId, "azure-openai-default"));

ChatModel azureOpenAi = new AzureOpenAiChatModel(scope, AiCloudCallDeadline.of(Duration.ofSeconds(30)),
        new AzureOpenAiRetryClassifier(), "gpt-4o", 500);
```

## Governed usage example

`GovernedChatModel` (`appbase-ai-core`) composes over any `ChatModel`, including this leaf,
with zero leaf-specific code — request/response redaction and content-free telemetry are
enforced identically regardless of provider:

```java
ChatModel governed = new GovernedChatModel(azureOpenAi, new DefaultChatRedactor(), ChatTelemetry.NOOP);
governed.complete(request).subscribe(response -> ...);
```

## Failure and cancellation semantics

This model translates every acquisition and call failure — synchronous or asynchronous — into a
secret-safe `ChatProviderException` (never chains the underlying cause), and the configured
`AiCloudCallDeadline` actually bounds and cancels a hanging call for both `complete()` and
`stream()`. `AzureOpenAiChatModelContractTest` (N05) proves this formally against the shared
`AiCloudBoundaryContractTest` kit, the same contract every Cloud leaf in this epic now proves.

## Tests

`AzureOpenAiChatModelTest` is this leaf's own fixture-based suite, built on
`FakeAzureOpenAiChatClient` (a hand-written `AzureOpenAiChatClient` test double exercising
exactly the two operations this leaf calls). It deliberately does not reuse the shared
`ProviderLeafConformance` kit from `appbase-ai-core`, for the same reason `BedrockChatModelTest`
and `VertexAiChatModelTest` do not: this leaf's retry classifier does not extract a specific
retry-after delay the shared kit's throttled fixture asserts. `AzureOpenAiChatModelContractTest`
additionally proves the shared Cloud boundary contract (N05).

Unlike the GCP Vertex AI and AWS Bedrock leaves, `stream()`'s full successful content-iteration
path IS exercised by an executed test here, not just disclosed as a gap: the SDK's
`AsyncStreamResponse` is a plain interface with no undocumented constructor dependency, so
`FakeAsyncStreamResponse` drives real chunk delivery through the real
`AsyncStreamResponse.Handler` callbacks `AzureOpenAiChatModel` registers, covering multi-chunk
delta accumulation and the terminal finish-reason chunk end to end.

Run this leaf's own tests from the repository root:

```sh
mvn -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-azure/appbase-client-cloud-azure-openai -am test
```
