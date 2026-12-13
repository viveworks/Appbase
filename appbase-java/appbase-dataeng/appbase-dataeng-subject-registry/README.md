# Appbase Data Engineering Subject Registry

This public module is the provider-neutral contract for the tenant-scoped subject/location inventory used by data-subject erasure. It defines identities and durable registry operations; provider persistence arrives in later P03-E14 nodes.

## Security and ordering contract

Requester verification and tenant authorization happen before subject resolution or protected-location discovery. Raw identifiers enter only `SubjectResolutionService`; `SubjectResolutionGate` normalizes wrong-tenant, ambiguous, stale-alias, empty, unavailable, and timed-out outcomes to the same `SubjectResolutionException`. `RawSubjectIdentifier.toString()` redacts its value, and implementations must keep raw values out of logs, metrics, traces, provider tags, and exception messages.

`ErasureGeneration` is bound to a `CanonicalSubjectRef`. `SubjectRegistryService.allocateGeneration` fences all subsequent writes, rotations, alias operations, snapshots, and restores. `registerWrite` is synchronous by contract: an owning data write must not commit until its complete registry record commits. `validateRestore` rejects foreign or stale generations through one non-disclosing fence error.

## Registered inventory

`SubjectLocationRegistration` records the generation, opaque location identity, `LocationClass`, `ErasureMechanism`, key-material reference, pinned transform/version and derived-data classification, downstream processor, backup/replica expiry bounds, and verification state. Mechanism-specific data is mandatory: crypto-shred needs a key reference, re-materialization needs transform metadata, and processor notification needs a processor reference.

`SubjectRegistrySnapshot` is immutable and generation-bound. It cannot mix future/foreign alias history or locations from another generation. `AliasHistoryEntry` preserves opaque merge/split/bind/retire history without storing a raw identifier.

## Public entry points

- Identity: `CanonicalSubjectRef`, `RawSubjectIdentifier`, `SubjectAlias`, `AliasHistoryEntry`.
- Fencing: `ErasureGeneration`, `GenerationFenceViolationException`.
- Inventory: `SubjectLocationRegistration`, `SubjectRegistrySnapshot`, `BackupBound`, `TransformReference`.
- Services: `SubjectResolutionService`, `SubjectResolutionGate`, `SubjectRegistryService`.

## Compatibility and verification

`src/test/resources/api-baseline.txt` is the initial public binary/type baseline. `PublicApiBaselineTest` compares it to the public top-level classes built into the artifact. Contract tests also cover JSON round trips, redaction, alias tenant binding, mechanism-specific registration, snapshot generation isolation, and restore fencing.

Run:

```sh
mvn -f appbase-java/appbase-dataeng/pom.xml verify
```

Limitations: this N01 module contains contracts, not a durable registry backend. It does not itself prove transactional uniqueness, persistence recovery, or provider backup lifecycle; those require N02 integration evidence.
