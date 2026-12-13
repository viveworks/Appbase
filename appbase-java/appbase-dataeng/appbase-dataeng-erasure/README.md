# Appbase Data Engineering Erasure

This public module defines provider-neutral contracts for authenticated, tenant-scoped data-subject erasure. `ErasureService` accepts an already-resolved `ErasureRequest`; requester verification and subject resolution occur first, before any protected registry or location lookup.

## Request and authorization

An `ErasureRequest` binds the authenticated tenant to the canonical subject and carries requester verification, legal basis, logical scope, correlation identity, and an `ErasureRequestFingerprint`. The fingerprint separates a caller-stable idempotency key from the canonical digest of tenant, subject, scope, basis, and payload. Repeating both values returns the existing receipt; reusing the key with changed content raises `ErasureRequestConflictException`.

`RequesterVerificationGate` and `ErasurePolicyGate` provide bounded, uniform fail-closed surfaces for missing, empty, malformed, unavailable, timed-out, or indeterminate results. `ErasurePolicy` is the only governance seam and never executes deletion. `ErasureApproval` rejects a second approval from the requesting principal.

## Durable lifecycle

`ErasureReceiptRepository` is the atomic receipt, idempotency, claim/takeover, transition, cancellation, and reconciliation seam. `ErasureClaim` permits takeover only after lease expiry with a higher fencing token. `ErasureTransition` accepts only monotonic transitions allowed by `ErasureStatus`; terminal states cannot regress.

Every `ErasureReceipt` is generation-fenced and carries complete location and processor manifests. `COMPLETED` is valid only when every location is effective or an approved exception, every processor is acknowledged or excepted, evidence is authenticated, and `overallEffectiveAt` equals the latest verified manifest time. Request time, dispatch acknowledgement, provider HTTP success, scheduled destruction, missing receipt, or an unexpired registry backup is never completion evidence.

## Evidence and telemetry

`ErasureEvidenceReference` carries a sanitized reference, source kind, observation/expiry times, and verified-authenticity state. `ProcessorReceipt` requires authenticated terminal evidence for acknowledgement. `ErasureMetricEvent` deliberately has no tenant, subject, raw identifier, correlation, or provider reference; higher-cardinality durable detail belongs in `ErasureAuditEvent` and the owning evidence systems.

## Public entry points

- Service/policy: `ErasureService`, `ErasurePolicy`, `ErasurePolicyGate`, `RequesterVerificationService`.
- Models: `ErasureRequest`, `ErasureReceipt`, `ErasureManifestEntry`, `ProcessorReceipt`.
- Lifecycle: `ErasureReceiptRepository`, `ErasureClaim`, `ErasureTransition`, `ErasureStatus`.
- Evidence/sinks: `ErasureEvidenceReference`, `ErasureAuditSink`, `ErasureMetricSink`.

## Compatibility and verification

`src/test/resources/api-baseline.txt` is the initial public binary/type baseline. `PublicApiBaselineTest` compares it to the public top-level classes built into the artifact. Contract tests cover serialization, tenant binding, fail-closed authorization, dual approval, fingerprint conflicts, lifecycle/takeover fencing, manifest completion, evidence, processor receipts, and telemetry redaction.

Run:

```sh
mvn -f appbase-java/appbase-dataeng/pom.xml verify
```

Limitations: N01 defines contracts only. Registry persistence, crypto-shred and KMS calls, physical purge, re-materialization, downstream delivery, audit rewriting, and the later dual blocking/reactive service topology require N02-N06 runtime evidence.
