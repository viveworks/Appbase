# Appbase Data Engineering Erasure

This public module defines provider-neutral contracts for authenticated, tenant-scoped data-subject erasure. `ErasureService` accepts an already-resolved `ErasureRequest`; raw identifiers are resolved first through the subject-registry module's authorized `SubjectResolutionService`.

`ErasurePolicy` is the sole governance seam. It returns a normalized allow, deny, legal-hold, or partial-exception decision and never executes deletion. Missing, malformed, timed-out, or indeterminate policy results must fail closed.

Every `ErasureReceipt` is generation-fenced and carries an explicit per-location manifest. `COMPLETED` is valid only when every entry is effective or an approved exception and `overallEffectiveAt` equals the latest verified manifest time. A request time, dispatch acknowledgement, provider HTTP success, disabled key, scheduled destruction, missing receipt, or unexpired registry backup is never completion evidence.

This N01 contract slice does not implement registry persistence, crypto-shred, provider KMS calls, purge adapters, audit rewriting, or the later dual blocking/reactive client-service topology.
