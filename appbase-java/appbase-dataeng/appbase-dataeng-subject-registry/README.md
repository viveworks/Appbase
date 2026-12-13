# Appbase Data Engineering Subject Registry

This public module defines tenant-scoped canonical subject identity and monotonic erasure-generation contracts. A raw identifier may enter only through `SubjectResolutionService`; callers must authenticate and authorize the tenant before resolution. Implementations normalize foreign-tenant, ambiguous, stale-alias, and unauthorized failures so they cannot disclose whether a subject exists.

`ErasureGeneration` is bound to a `CanonicalSubjectRef`, not a caller-provided global number. Persistence, alias history, location inventory, backup bounds, transactional snapshots, and restore fences are delivered by later P03-E14 slices against these identities.

Raw identifier values are sensitive. `RawSubjectIdentifier.toString()` always redacts them; implementations must also exclude them from logs, metrics, traces, provider tags, and exception text.
