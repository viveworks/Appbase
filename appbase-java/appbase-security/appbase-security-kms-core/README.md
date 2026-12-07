# Appbase Security KMS Core

`appbase-security-kms-core` defines the provider-neutral reactive contracts used by managed key
management integrations. It owns portable aliases and opaque versions, immutable request/result
models, stable sanitized errors, bounded destroyable plaintext data keys, and the shared provider
conformance kit.

The module does not discover cloud credentials, expose provider resource names as portable identity,
or return managed master-key material. Provider leaves adapt these contracts to their SDKs and reuse
the Cloud-owned credential path.

## Dependency

```xml
<dependency>
    <groupId>com.viveworks.appbase</groupId>
    <artifactId>appbase-security-kms-core</artifactId>
    <version>${appbase.version}</version>
</dependency>
```

## Contract shape

`KmsProvider` returns Reactor `Mono` values for bounded operations and a demand-aware `Flux` for
version enumeration. Inputs are validated before provider work begins. Cryptographic failures are
reported with `KmsException` and a stable `KmsErrorCode`; provider payloads and secret values never
appear in those errors.

Plaintext envelope data keys are held only in `DestroyableSecret`. Callers must use try-with-resources
or call `close()` as soon as the operation finishes. `copyBytes()` always returns a defensive copy and
refuses after destruction.

## Authenticated envelopes

`KmsEnvelopeService` requests a fresh 256-bit data key from the provider, encrypts payload bytes with
AES-256-GCM, and destroys the plaintext key on completion, error, or cancellation. Each envelope pins
the resolved provider version. Its authenticated header binds the portable alias, opaque version,
key-encryption and content algorithms, encrypted data key, randomized nonce, and the caller's sorted
authenticated context. Changing any bound value makes decryption fail with the sanitized
`INTEGRITY_FAILURE` category.

```java
KmsEnvelopeService envelopes = new KmsEnvelopeService(provider);
AuthenticatedContext context = AuthenticatedContext.of(Map.of("tenant", "tenant-7"));

Mono<EncryptedEnvelope> encrypted = envelopes.encrypt(new EnvelopeEncryptRequest(
        KeyReference.alias(KeyAlias.of("orders")),
        KmsAlgorithm.AES_256_GCM,
        payload,
        context));

Mono<DecryptResult> plaintext = encrypted.flatMap(value ->
        envelopes.decrypt(new EnvelopeDecryptRequest(value, context)));
```

Use `KmsEnvelopeCodec` for bounded binary transport. The decoder rejects unknown formats,
truncation, oversized fields, and trailing bytes. Provider capability and payload limits are checked
before a provider transport is invoked; applications must not retry `INTEGRITY_FAILURE`.

## Provider conformance

Provider modules consume the core test JAR and inherit `KmsProviderContract`. The deterministic
fixture is deliberately non-production and exists only in that test artifact.

Run the focused suite from the repository root:

```shell
mvn -pl appbase-java/appbase-security/appbase-security-kms-core -am test
```
